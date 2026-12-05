package org.hp.hpslib.tinkers.material;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.minecraft.util.GsonHelper;
import slimeknights.tconstruct.library.materials.stats.MaterialStatsId;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** 单个匠魂材料的物性三围配置（硬度、密度、韧性及自定义数值）与公式覆盖选项。 */
public record MaterialProperties(Map<String, Double> values, Set<MaterialStatsId> exclude, boolean replace) {
    public static final String HARDNESS = "hardness";
    public static final String DENSITY = "density";
    public static final String TOUGHNESS = "toughness";

    /** 从材料 stats JSON 的 properties 字段解析材料三围与选项。 */
    public static MaterialProperties parse(JsonObject json) {
        Map<String, Double> values = new LinkedHashMap<>();
        values.put(HARDNESS, 0d);
        values.put(DENSITY, 0d);
        values.put(TOUGHNESS, 0d);
        for (Map.Entry<String, JsonElement> entry : json.entrySet()) {
            if (entry.getValue() instanceof JsonPrimitive primitive && primitive.isNumber()) {
                values.put(entry.getKey(), primitive.getAsDouble());
            }
        }
        Set<MaterialStatsId> exclude = new LinkedHashSet<>();
        for (JsonElement element : GsonHelper.getAsJsonArray(json, "exclude", new JsonArray())) {
            exclude.add(new MaterialStatsId(GsonHelper.convertToString(element, "exclude")));
        }
        return new MaterialProperties(Collections.unmodifiableMap(values), Set.copyOf(exclude), GsonHelper.getAsBoolean(json, "replace", false));
    }

    /** 读取指定键的物性数值，未设置时返回 0。 */
    public double get(String key) {
        return this.values.getOrDefault(key, 0d);
    }

    /** 返回材料硬度。 */
    public double hardness() {
        return this.get(HARDNESS);
    }

    /** 返回材料密度。 */
    public double density() {
        return this.get(DENSITY);
    }

    /** 返回材料韧性。 */
    public double toughness() {
        return this.get(TOUGHNESS);
    }
}
