package org.hp.mcr_blocks_fix;

import com.mojang.logging.LogUtils;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import org.slf4j.Logger;

// MCreator 方块硬编码挖掘修复模组入口类
@Mod(McrBlocksFix.MODID)
public class McrBlocksFix {

    public static final String MODID = "mcr_blocks_fix";
    private static final Logger LOGGER = LogUtils.getLogger();

    public McrBlocksFix(IEventBus modEventBus, ModContainer modContainer) {
        modEventBus.addListener(this::commonSetup);
        modContainer.registerConfig(ModConfig.Type.COMMON, Config.SPEC);
    }

    private void commonSetup(final FMLCommonSetupEvent event) {
        // 输出当前模组筛选配置，方便整合包开发者确认扫描结果
        LOGGER.info("Loaded {} whitelist mod ids, {} blacklist mod ids, and {} detected MCreator mod ids",
                Config.whitelistModIds.size(), Config.blacklistModIds.size(), Config.detectedModIds.size());
    }
}
