package org.hp.hpslib.bridge;

import net.neoforged.neoforgespi.ILaunchContext;
import net.neoforged.neoforgespi.locating.IDiscoveryPipeline;

public final class ArchiveLocator implements net.neoforged.neoforgespi.locating.IModFileCandidateLocator {
    @Override public int getPriority() { return HIGHEST_SYSTEM_PRIORITY + 1; }
    @Override public void findCandidates(ILaunchContext context, IDiscoveryPipeline pipeline) {
        ((net.neoforged.neoforgespi.locating.IModFileCandidateLocator) RuntimeLink.get(0)).findCandidates(context, pipeline);
    }
}
