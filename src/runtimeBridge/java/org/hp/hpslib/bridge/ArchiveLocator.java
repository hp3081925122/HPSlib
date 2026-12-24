package org.hp.hpslib.bridge;

public final class ArchiveLocator extends net.minecraftforge.fml.loading.moddiscovery.AbstractJarFileModLocator {
    @Override public String name() { return "HPSlib bridge (__OWNER__)"; }
    @Override public void initArguments(java.util.Map<String, ?> arguments) {
        ((net.minecraftforge.forgespi.locating.IModLocator) RuntimeLink.get(0)).initArguments(arguments);
    }
    @Override public java.util.stream.Stream<java.nio.file.Path> scanCandidates() {
        return java.util.stream.Stream.empty();
    }
}
