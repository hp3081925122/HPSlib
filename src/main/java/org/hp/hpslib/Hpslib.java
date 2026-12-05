package org.hp.hpslib;

import net.minecraftforge.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

// HPSlib 统一独立前置库主入口，提供跨模组复用的界面控件、自适应布局与可选 JEI/EMI 兼容能力。
@Mod(Hpslib.MOD_ID)
public final class Hpslib {
    public static final String MOD_ID = "hpslib";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public Hpslib() {
    }
}
