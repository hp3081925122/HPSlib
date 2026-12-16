package org.hp.hpslib;

import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.hp.hpslib.item.HpsItems;
import org.hp.hpslib.tinkers.HpslibTinkers;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

// HPSlib 统一独立前置库主入口，提供跨模组复用的界面控件、自适应布局以及可选 JEI/EMI/FTB/匠魂兼容能力。
@Mod(Hpslib.MOD_ID)
public final class Hpslib {
    public static final String MOD_ID = "hpslib";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public Hpslib() {
        IEventBus modEventBus = FMLJavaModLoadingContext.get().getModEventBus();
        HpsItems.register(modEventBus);
        // 仅在同时安装匠魂与 Mantle 时初始化匠魂可选模块，未安装时不加载任何匠魂类。
        if (ModList.get().isLoaded("tconstruct") && ModList.get().isLoaded("mantle")) {
            HpslibTinkers.init(modEventBus);
        }
    }
}
