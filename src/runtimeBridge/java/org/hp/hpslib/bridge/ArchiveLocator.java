package org.hp.hpslib.bridge;

public final class ArchiveLocator extends net.minecraftforge.fml.loading.moddiscovery.AbstractJarFileModLocator {
    @Override public String name() { return "HPSlib bridge (__OWNER__)"; }
    @Override public void initArguments(java.util.Map<String, ?> arguments) {
        Object locator = RuntimeLink.tryGet(0);
        if (locator != null) ((net.minecraftforge.forgespi.locating.IModLocator) locator).initArguments(arguments);
    }
    @Override public java.util.stream.Stream<java.nio.file.Path> scanCandidates() {
        return java.util.stream.Stream.empty();
    }
}
