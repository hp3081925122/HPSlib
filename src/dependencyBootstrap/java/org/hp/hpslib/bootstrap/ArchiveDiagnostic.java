package org.hp.hpslib.bootstrap;

import com.electronwill.nightconfig.core.UnmodifiableConfig;
import com.electronwill.nightconfig.toml.TomlFormat;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.jar.JarFile;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.hp.hpslib.bootstrap.ModExclusionBootstrap.Candidate;
import org.hp.hpslib.bootstrap.ModExclusionBootstrap.Rule;

/** 仅在必需原包校验失败后生成原生 FML 风格提示，不参与匹配或加载。 */
final class ArchiveDiagnostic {
    private static final Pattern FORMAT_CODE = Pattern.compile("§.");
    enum Problem { MISSING, INVALID, DUPLICATE, PROTECTED, VERSION, MARKER, HASH, NAME, UNREADABLE }

    record Info(String name, String version, String url, boolean explicitName) {
        // 兼容未写入展示字段的已发布旧附属，仅对已核对过的原包哈希提供默认显示信息。
        static Info read(Properties data, int index, String[] fields) {
            String prefix = "rule." + index + ".";
            Info fallback = switch (fields[3].toLowerCase(Locale.ROOT)) {
                case "b06ef313f1759c04a28587ceecf8c6d838ac079be55b1a89ad9aa8a58907079f" ->
                        new Info("Atum 2", "2.2.12", "https://www.curseforge.com/minecraft/mc-mods/atum/files/3990329", true);
                case "c0b967220e751629da248151a30d8d21f9cf3afc6c92da0aa8bd838a05f8fd7a" ->
                        new Info("Stalwart Dungeons", "1.2.8", "https://www.curseforge.com/minecraft/mc-mods/stalwart-dungeons/files/4703671", true);
                default -> new Info(fields[0], fields[2], "", false);
            };
            String name = clean(data.getProperty(prefix + "displayName", ""), 96);
            String version = clean(data.getProperty(prefix + "requiredVersion", ""), 64);
            String url = data.getProperty(prefix + "downloadUrl", "");
            boolean hasExplicitName = !name.isBlank() || fallback.explicitName();
            return new Info(name.isBlank() ? fallback.name() : name,
                    version.isBlank() ? fallback.version() : version,
                    validUrl(url) ? url : fallback.url(),
                    hasExplicitName);
        }

        private static boolean validUrl(String value) {
            if (value.isEmpty() || value.length() > 512 || !value.equals(clean(value, 512))) return false;
            try {
                URI uri = URI.create(value);
                return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && uri.getUserInfo() == null;
            } catch (IllegalArgumentException invalid) {
                return false;
            }
        }
    }

    private ArchiveDiagnostic() {}

    static boolean chinese(Path options) {
        if (Files.isRegularFile(options)) {
            try (var lines = Files.lines(options)) {
                var lang = lines.limit(2048).filter(s -> s.startsWith("lang:")).findFirst();
                if (lang.isPresent()) return lang.get().toLowerCase(Locale.ROOT).startsWith("lang:zh");
            } catch (IOException | java.io.UncheckedIOException ignored) {
                // 配置不可读时使用系统语言。
            }
        }
        return "zh".equals(Locale.getDefault().getLanguage());
    }

    static String clean(String value, int max) {
        if (value == null) return "";
        return value.substring(0, Math.min(value.length(), max)).replaceAll("[\\p{Cntrl}\\p{Cf}§]", "").strip();
    }

    static String stripFormatting(String value) {
        return value == null ? "" : FORMAT_CODE.matcher(value).replaceAll("");
    }

    /** 旧附属未写 ownerDisplayName 时，自动从其内嵌 game.jar 的模组清单读取 displayName。 */
    static String readEmbeddedDisplayName(JarFile addonJar, String gameEntryPath, String ownerId) {
        var entry = addonJar.getJarEntry(gameEntryPath);
        if (entry == null) return "";
        try (var zin = new ZipInputStream(addonJar.getInputStream(entry))) {
            ZipEntry inner;
            while ((inner = zin.getNextEntry()) != null) {
                String name = inner.getName();
                if (!"META-INF/neoforge.mods.toml".equals(name) && !"META-INF/mods.toml".equals(name)) continue;
                String text = new String(zin.readNBytes(256 * 1024), StandardCharsets.UTF_8);
                List<? extends UnmodifiableConfig> mods = TomlFormat.instance().createParser().parse(text).get("mods");
                if (mods == null) continue;
                for (var mod : mods) {
                    if (!ownerId.equals(mod.get("modId"))) continue;
                    String display = clean(mod.getOrElse("displayName", ""), 96);
                    if (!display.isEmpty() && !display.contains("${")) return display;
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // 读取失败时回退至附属 ID。
        }
        return "";
    }

    static String message(String owner, String ownerDisplayName, Rule rule, List<Candidate> candidates, Problem problem, boolean zh) {
        Info info = rule.info();
        String addon = clean(ownerDisplayName, 96);
        if (addon.isEmpty()) addon = owner;

        String targetName = info.name();
        if (!info.explicitName() && !candidates.isEmpty()) {
            String candidateName = clean(candidates.get(0).displayName(), 96);
            if (!candidateName.isEmpty() && !candidateName.contains("${")) targetName = candidateName;
        }
        if (targetName.isBlank()) targetName = rule.target();

        String reqVer = clean(info.version(), 64);
        String reqFile = clean(rule.requiredFile(), 255);
        String actual = candidates.isEmpty() ? "" : clean(candidates.get(0).version(), 64);
        String file = candidates.isEmpty() ? reqFile : filename(candidates.get(0));

        // 第一行：仿原版 FML 缺失依赖卡片，统一拼出附属名、目标原包名、版本与必需文件路径。
        StringBuilder line1 = new StringBuilder();
        if (zh) {
            line1.append("模组 §e").append(addon).append("§r 需要原包 §6").append(targetName).append("§r");
            if (!reqVer.isEmpty()) line1.append(" §o").append(reqVer).append("§r");
            if (!reqFile.isEmpty()) line1.append("（§fmods/").append(reqFile).append("§r）");
        } else {
            line1.append("Mod §e").append(addon).append("§r requires §6").append(targetName).append("§r");
            if (!reqVer.isEmpty()) line1.append(" §o").append(reqVer).append("§r");
            if (!reqFile.isEmpty()) line1.append(" (§fmods/").append(reqFile).append("§r)");
        }

        // 第二行：仿原版 FML 灰字状态说明，标明当前缺失、版本不符、文件名或哈希等问题。
        String line2 = switch (problem) {
            case MISSING -> zh
                    ? "§7目前 §6" + targetName + "§r§7 是 §o未安装§r"
                    : "§7Currently, §6" + targetName + "§r§7 is §onot installed§r";
            case VERSION -> {
                String shown = actual.isEmpty() || actual.contains("$")
                        ? (zh ? "版本无法识别" : "unknown version")
                        : actual;
                yield zh
                        ? "§7目前 §6" + targetName + "§r§7 是 §o" + shown + "§r"
                        : "§7Currently, §6" + targetName + "§r§7 is §o" + shown + "§r";
            }
            case NAME -> zh
                    ? "§7目前文件名为 §o" + file + "§r§7，请改为 §f" + reqFile + "§r"
                    : "§7Currently found §o" + file + "§r§7, expected filename §f" + reqFile + "§r";
            case HASH -> zh
                    ? "§7目前 §o" + file + "§r§7 的 SHA-256 校验不匹配（请使用官方原版文件）"
                    : "§7Currently §o" + file + "§r§7 has a mismatched SHA-256 (use the official unmodified copy)";
            case DUPLICATE -> {
                String files = candidates.stream().map(ArchiveDiagnostic::filename).distinct()
                        .collect(Collectors.joining(zh ? "、" : ", "));
                yield zh
                        ? "§7目前检测到重复文件：§o" + files + "§r"
                        : "§7Currently found duplicate copies: §o" + files + "§r";
            }
            case INVALID -> zh
                    ? "§7目前 §o" + file + "§r§7 无法识别为有效原包"
                    : "§7Currently §o" + file + "§r§7 is not a recognized archive";
            case PROTECTED -> zh
                    ? "§7目前 §o" + file + "§r§7 的封装格式不受支持"
                    : "§7Currently §o" + file + "§r§7 has an unsupported archive layout";
            case MARKER -> zh
                    ? "§7目前 §o" + file + "§r§7 缺少模组入口类"
                    : "§7Currently §o" + file + "§r§7 lacks the mod entry class";
            case UNREADABLE -> zh
                    ? "§7目前无法读取 §o" + file + "§r"
                    : "§7Currently unable to read §o" + file + "§r";
        };

        StringBuilder out = new StringBuilder().append(line1).append('\n').append(line2);
        if (!info.url().isEmpty()) {
            out.append('\n').append(zh ? "§7下载：§r" : "§7Download: §r").append(info.url());
        }
        return out.toString();
    }

    private static String filename(Candidate candidate) {
        return clean(candidate.file().getFileName().toString(), 255);
    }
}
