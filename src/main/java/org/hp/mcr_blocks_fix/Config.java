package org.hp.mcr_blocks_fix;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.neoforge.common.ModConfigSpec;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

// 定义早期转换服务和 NeoForge 配置共用的模组筛选列表
@EventBusSubscriber(modid = McrBlocksFix.MODID)
public class Config {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    private static final ModConfigSpec.ConfigValue<List<? extends String>> WHITELIST_MOD_IDS = BUILDER
            .comment("强制转换的模组 ID，优先级高于黑名单和自动扫描")
            .defineListAllowEmpty("whitelistModIds", List.of(), Config::validateModId);

    private static final ModConfigSpec.ConfigValue<List<? extends String>> BLACKLIST_MOD_IDS = BUILDER
            .comment("禁止转换的模组 ID，白名单中的模组仍然优先")
            .defineListAllowEmpty("blacklistModIds", List.of(), Config::validateModId);

    private static final ModConfigSpec.ConfigValue<List<? extends String>> DETECTED_MOD_IDS = BUILDER
            .comment("自动扫描发现的 MCreator 模组 ID，仅用于查看，每次启动会自动更新")
            .defineListAllowEmpty("detectedModIds", List.of(), Config::validateModId);

    static final ModConfigSpec SPEC = BUILDER.build();

    public static Set<String> whitelistModIds = Set.of();
    public static Set<String> blacklistModIds = Set.of();
    public static Set<String> detectedModIds = Set.of();

    // 验证配置中的模组 ID 格式，避免早期转换阶段读取无效值
    private static boolean validateModId(final Object value) {
        return value instanceof String modId && modId.matches("[a-z0-9_.-]+");
    }

    // 将配置列表转换成保持顺序的集合供主模组日志使用
    private static Set<String> toSet(final List<? extends String> values) {
        return values.stream().map(String::valueOf).collect(Collectors.toCollection(LinkedHashSet::new));
    }

    @SubscribeEvent
    static void onLoad(final ModConfigEvent event) {
        if (event.getConfig().getSpec() != SPEC) {
            return;
        }
        whitelistModIds = toSet(WHITELIST_MOD_IDS.get());
        blacklistModIds = toSet(BLACKLIST_MOD_IDS.get());
        detectedModIds = toSet(DETECTED_MOD_IDS.get());
    }
}
