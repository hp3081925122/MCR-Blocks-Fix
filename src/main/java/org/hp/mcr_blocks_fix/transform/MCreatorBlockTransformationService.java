package org.hp.mcr_blocks_fix.transform;

import cpw.mods.modlauncher.api.IEnvironment;
import cpw.mods.modlauncher.api.IModuleLayerManager;
import cpw.mods.modlauncher.api.ITransformationService;
import cpw.mods.modlauncher.api.ITransformer;
import net.neoforged.fml.loading.LoadingModList;
import net.neoforged.neoforgespi.language.IModFileInfo;
import net.neoforged.neoforgespi.language.IModInfo;
import net.neoforged.neoforgespi.locating.IModFile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.jar.JarFile;
import java.util.stream.Collectors;
import java.util.stream.Stream;

// 在 ModLauncher 早期阶段扫描模组方块类并注册 ASM 转换器
public final class MCreatorBlockTransformationService implements ITransformationService {
    private static final Logger LOGGER = LoggerFactory.getLogger("McrBlocksFixTransformer");
    private static final Set<String> TARGET_CLASSES = new LinkedHashSet<>();
    private static final Path CONFIG_PATH = Path.of("config", "mcr_blocks_fix-common.toml");
    private static boolean scanned;

    @Override
    public String name() {
        return "mcr_blocks_fix";
    }

    @Override
    public void initialize(final IEnvironment environment) {
    }

    @Override
    public List<ITransformationService.Resource> completeScan(final IModuleLayerManager layerManager) {
        scanTargets();
        return Collections.emptyList();
    }

    @Override
    public void onLoad(final IEnvironment environment, final Set<String> otherServices) {
    }

    @Override
    public List<? extends ITransformer<?>> transformers() {
        scanTargets();
        if (TARGET_CLASSES.isEmpty()) {
            return Collections.emptyList();
        }
        return List.of(new MCreatorBlockTransformer(TARGET_CLASSES));
    }

    // 扫描所有模组并按照白名单、黑名单、自动识别的优先级确定转换目标
    private static synchronized void scanTargets() {
        if (scanned) {
            return;
        }
        scanned = true;

        try {
            LoadingModList loadingModList = LoadingModList.get();
            if (loadingModList == null) {
                return;
            }

            Set<String> whitelistModIds = readConfigList("whitelistModIds");
            Set<String> blacklistModIds = readConfigList("blacklistModIds");
            LinkedHashSet<String> detectedModIds = new LinkedHashSet<>();

            for (IModFileInfo modFileInfo : loadingModList.getModFiles()) {
                IModFile modFile = modFileInfo.getFile();
                if (modFile == null) {
                    continue;
                }

                Set<String> autoDetectedClasses = scanModFile(modFile, ScanMode.STRICT);
                for (IModInfo modInfo : modFileInfo.getMods()) {
                    String modId = modInfo.getModId();
                    boolean isAutoMcreatorMod = hasMcreatorFeature(modId, modInfo.getNamespace())
                            || !autoDetectedClasses.isEmpty();

                    // 任一识别条件成立就记录模组，即使该模组随后被黑名单排除也要写入配置
                    if (isAutoMcreatorMod) {
                        detectedModIds.add(modId);
                    }

                    // 白名单优先，白名单模组使用手动扫描范围
                    if (whitelistModIds.contains(modId)) {
                        TARGET_CLASSES.addAll(scanModFile(modFile, ScanMode.MANUAL));
                        continue;
                    }

                    // 黑名单阻止自动扫描结果进入转换目标
                    if (blacklistModIds.contains(modId)) {
                        continue;
                    }

                    // 没有手动配置时，只转换自动识别出的 MCreator 方块类
                    if (isAutoMcreatorMod) {
                        TARGET_CLASSES.addAll(autoDetectedClasses);
                    }
                }
            }

            writeDetectedModIds(detectedModIds);
            LOGGER.info("Prepared {} MCreator block classes for transformation; detected {} MCreator mod ids",
                    TARGET_CLASSES.size(), detectedModIds.size());
        } catch (Throwable throwable) {
            LOGGER.warn("Failed to scan MCreator block classes", throwable);
        }
    }

    // 根据模组文件类型扫描 JAR 或开发目录中的方块类
    private static Set<String> scanModFile(final IModFile modFile, final ScanMode scanMode) {
        Path path = getExistingModPath(modFile);
        if (path == null || !Files.exists(path, new LinkOption[0])) {
            return Collections.emptySet();
        }

        try {
            if (Files.isDirectory(path, new LinkOption[0])) {
                return scanDirectory(path, scanMode);
            }
            return scanJar(path, scanMode);
        } catch (IOException exception) {
            LOGGER.warn("Failed to scan mod file: {}", path, exception);
            return Collections.emptySet();
        }
    }

    // 获取 NeoForge 当前加载的模组文件路径，兼容普通路径与 SecureJar 两种来源
    private static Path getExistingModPath(final IModFile modFile) {
        Path path = modFile.getFilePath();
        if (path != null && Files.exists(path, new LinkOption[0])) {
            return path;
        }

        try {
            path = modFile.getSecureJar().getPrimaryPath();
            if (path != null && Files.exists(path, new LinkOption[0])) {
                return path;
            }
        } catch (Throwable ignored) {
            // 安全 JAR 路径不可用时继续返回空路径
        }

        return null;
    }

    // 扫描 JAR 内部的方块类并转换成 Java 类名
    private static Set<String> scanJar(final Path path, final ScanMode scanMode) throws IOException {
        LinkedHashSet<String> classes = new LinkedHashSet<>();
        try (JarFile jarFile = new JarFile(path.toFile())) {
            jarFile.stream()
                    .map(entry -> entry.getName())
                    .filter(entry -> isMcreatorBlockClass(entry, scanMode))
                    .map(MCreatorBlockTransformationService::toClassName)
                    .forEach(classes::add);
        }
        return classes;
    }

    // 扫描开发目录中的方块类并转换成 Java 类名
    private static Set<String> scanDirectory(final Path root, final ScanMode scanMode) throws IOException {
        LinkedHashSet<String> classes = new LinkedHashSet<>();
        try (Stream<Path> stream = Files.walk(root)) {
            stream.filter(path -> Files.isRegularFile(path, new LinkOption[0]))
                    .map(root::relativize)
                    .map(path -> path.toString().replace('\\', '/'))
                    .filter(path -> isMcreatorBlockClass(path, scanMode))
                    .map(MCreatorBlockTransformationService::toClassName)
                    .forEach(classes::add);
        }
        return classes;
    }

    // 以类路径中的 mcreator、方块目录和方块类名判断自动扫描目标
    private static boolean isMcreatorBlockClass(final String path, final ScanMode scanMode) {
        boolean blockClass = path.contains("/block/")
                && path.endsWith("Block.class")
                && !path.contains("$");
        if (!blockClass) {
            return false;
        }
        return scanMode == ScanMode.MANUAL
                || path.contains("/mcreator/")
                || path.startsWith("mcreator/");
    }

    // 判断模组 ID 或 namespace 是否包含 MCreator 特征
    private static boolean hasMcreatorFeature(final String modId, final String namespace) {
        String lowerModId = modId == null ? "" : modId.toLowerCase();
        String lowerNamespace = namespace == null ? "" : namespace.toLowerCase();
        return lowerModId.contains("mcreator") || lowerNamespace.contains("mcreator");
    }

    // 将资源路径转换为 ModLauncher 使用的二进制类名
    private static String toClassName(final String path) {
        return path.substring(0, path.length() - ".class".length()).replace('/', '.');
    }

    // 读取早于 NeoForge 配置加载阶段可用的 TOML 列表配置
    private static Set<String> readConfigList(final String key) {
        ensureConfigFile();
        LinkedHashSet<String> values = new LinkedHashSet<>();
        if (!Files.exists(CONFIG_PATH, new LinkOption[0])) {
            return values;
        }

        try {
            for (String line : Files.readAllLines(CONFIG_PATH, StandardCharsets.UTF_8)) {
                String trimmed = line.trim();
                String prefix = key + " = [";
                if (!trimmed.startsWith(prefix)) {
                    continue;
                }

                int start = trimmed.indexOf('[');
                int end = trimmed.indexOf(']', start + 1);
                if (start < 0 || end < 0) {
                    continue;
                }

                Arrays.stream(trimmed.substring(start + 1, end).split(","))
                        .map(String::trim)
                        .map(value -> value.replace("\"", ""))
                        .filter(value -> !value.isBlank())
                        .forEach(values::add);
            }
        } catch (IOException exception) {
            LOGGER.warn("Failed to read early transformer config: {}", CONFIG_PATH, exception);
        }

        return values;
    }

    // 首次启动时创建白名单、黑名单和自动扫描结果配置
    private static void ensureConfigFile() {
        if (Files.exists(CONFIG_PATH, new LinkOption[0])) {
            return;
        }

        try {
            Files.createDirectories(CONFIG_PATH.getParent());
            Files.writeString(CONFIG_PATH,
                    "# 强制转换的模组 ID，优先级高于黑名单和自动扫描\n"
                            + "whitelistModIds = []\n"
                            + "# 禁止转换的模组 ID，白名单中的模组仍然优先\n"
                            + "blacklistModIds = []\n"
                            + "# 自动扫描发现的 MCreator 模组 ID，仅用于查看\n"
                            + "detectedModIds = []\n",
                    StandardCharsets.UTF_8);
        } catch (IOException exception) {
            LOGGER.warn("Failed to create early transformer config: {}", CONFIG_PATH, exception);
        }
    }

    // 每次启动后覆盖自动扫描结果，让整合包开发者能直接发现 MCreator 模组
    private static void writeDetectedModIds(final Set<String> detectedModIds) {
        ensureConfigFile();
        if (!Files.exists(CONFIG_PATH, new LinkOption[0])) {
            return;
        }

        try {
            ArrayList<String> output = new ArrayList<>();
            boolean replaced = false;
            for (String line : Files.readAllLines(CONFIG_PATH, StandardCharsets.UTF_8)) {
                if (line.trim().startsWith("detectedModIds = [")) {
                    output.add(toTomlListLine("detectedModIds", detectedModIds));
                    replaced = true;
                } else {
                    output.add(line);
                }
            }

            if (!replaced) {
                if (!output.isEmpty() && !output.get(output.size() - 1).isBlank()) {
                    output.add("");
                }
                output.add("# 自动扫描发现的 MCreator 模组 ID，仅用于查看");
                output.add(toTomlListLine("detectedModIds", detectedModIds));
            }

            Files.write(CONFIG_PATH, output, StandardCharsets.UTF_8, new OpenOption[0]);
        } catch (IOException exception) {
            LOGGER.warn("Failed to write detected MCreator mod ids: {}", CONFIG_PATH, exception);
        }
    }

    // 生成稳定排序的 TOML 列表，减少整合包配置文件无意义的变动
    private static String toTomlListLine(final String key, final Set<String> values) {
        return key + " = ["
                + values.stream().sorted().map(value -> "\"" + value + "\"").collect(Collectors.joining(", "))
                + "]";
    }

    private enum ScanMode {
        STRICT,
        MANUAL
    }
}
