package org.hp.hpslib.bridge;

import net.minecraftforge.forgespi.locating.IModFile;

public final class AddonLocator extends net.minecraftforge.fml.loading.moddiscovery.AbstractJarFileDependencyLocator {
    @Override public String name() { return "HPSlib dependencies (__OWNER__)"; }
    @Override public void initArguments(java.util.Map<String, ?> arguments) {}
    @Override public java.util.List<IModFile> scanMods(Iterable<IModFile> candidates) {
        Object locator = RuntimeLink.tryGet(1);
        if (locator == null) {
            String msg = RuntimeLink.failureMessage();
            if (msg != null) {
                throw new net.minecraftforge.fml.loading.EarlyLoadingException(
                        "HPSlib: " + msg.replaceAll("§.", "").replace('\n', ' '), null,
                        java.util.List.of(new net.minecraftforge.fml.loading.EarlyLoadingException.ExceptionData("{3}", msg)));
            }
            return java.util.List.of();
        }
        return ((net.minecraftforge.forgespi.locating.IDependencyLocator) locator).scanMods(candidates);
    }
}
