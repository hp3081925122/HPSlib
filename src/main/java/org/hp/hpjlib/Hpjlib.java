package org.hp.hpjlib;

import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

// HPJlib 独立前置模组主入口，提供跨附属复用的 JEI 与 EMI 适配能力。
@Mod(Hpjlib.MOD_ID)
public final class Hpjlib {
    public static final String MOD_ID = "hpjlib";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public Hpjlib() {
    }
}
