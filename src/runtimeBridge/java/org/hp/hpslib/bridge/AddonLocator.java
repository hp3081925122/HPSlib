package org.hp.hpslib.bridge;

import net.neoforged.neoforgespi.locating.IDiscoveryPipeline;
import net.neoforged.neoforgespi.locating.IModFile;

public final class AddonLocator implements net.neoforged.neoforgespi.locating.IDependencyLocator {
    @Override public void scanMods(java.util.List<IModFile> candidates, IDiscoveryPipeline pipeline) {
        ((net.neoforged.neoforgespi.locating.IDependencyLocator) RuntimeLink.get(1)).scanMods(candidates, pipeline);
    }
}
