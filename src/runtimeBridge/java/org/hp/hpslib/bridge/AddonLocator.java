package org.hp.hpslib.bridge;

import net.minecraftforge.forgespi.locating.IModFile;

public final class AddonLocator extends net.minecraftforge.fml.loading.moddiscovery.AbstractJarFileDependencyLocator {
    @Override public String name() { return "HPSlib dependencies (__OWNER__)"; }
    @Override public void initArguments(java.util.Map<String, ?> arguments) {}
    @Override public java.util.List<IModFile> scanMods(Iterable<IModFile> candidates) {
        return ((net.minecraftforge.forgespi.locating.IDependencyLocator) RuntimeLink.get(1)).scanMods(candidates);
    }
}
