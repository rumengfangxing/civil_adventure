package civil_adventure.score;

import civil_adventure.CivilAdventureMod;
import civil_adventure.faction.FactionDefinition;
import civil_adventure.faction.FactionRegistry;
import civil.CivilServices;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;

/**
 * 多派系高性能区块扫描器。
 * 1. 采用 LevelChunkSection.maybeHas 调色板快筛，同时覆盖派系自定义方块与全局 adventure_blocks 方块（修复 SCAN-01）。
 * 2. 动态读取全高度 Section。
 * 3. 整合文礼真实文明分（通过 BYPASS_CIVIL_OVERRIDE 绕过冒险区覆写，支持文明分反推敌对区域）。
 */
public final class AdventureScanner {

    /**
     * 线程本地放行标记：当内部扫描器或聚类器读取文礼真实文明分时置为 true，
     * 避免被 CivilizationScoreMixin 覆写为 0.0 导致文明永远无法顶回已形成的冒险区。
     */
    public static final ThreadLocal<Boolean> BYPASS_CIVIL_OVERRIDE =
            ThreadLocal.withInitial(() -> Boolean.FALSE);

    private AdventureScanner() {}

    /**
     * 读取指定坐标的文礼真实底层文明分（绕过本模组的冒险区归零拦截）。
     */
    public static double getRealCivilizationScore(ServerLevel level, BlockPos pos) {
        var civ = CivilServices.getCivilizationService();
        if (civ == null) return 0.0;
        BYPASS_CIVIL_OVERRIDE.set(Boolean.TRUE);
        try {
            return Math.max(0.0, civ.getScoreAt(level, pos));
        } catch (Exception ignored) {
            return 0.0;
        } finally {
            BYPASS_CIVIL_OVERRIDE.set(Boolean.FALSE);
        }
    }

    /**
     * 扫描指定区块，返回各派系分值数组（下标对应 FactionDefinition.index()）。
     */
    public static float[] scanChunkFactions(ServerLevel level, int cx, int cz) {
        return scanChunkFactions(level, null, cx, cz);
    }

    public static float[] scanChunkFactions(ServerLevel level, ChunkAccess chunkAccess, int cx, int cz) {
        int count = FactionRegistry.getFactionCount();
        float[] scores = new float[count];

        // 1. 获取文礼真实文明分 (Index 0)，支持玩家通过提升文明度顶回敌对冒险区
        BlockPos centerPos = new BlockPos((cx << 4) + 8, 64, (cz << 4) + 8);
        double cScore = getRealCivilizationScore(level, centerPos);
        if (cScore >= 0.5) {
            scores[0] = (float) cScore;
        }

        // 2. 扫描方块危险分（[修复 SCAN-01] 同时检查派系方块与全局 AdventureBlockLoader 权重）
        boolean hasFactionBlocks = FactionRegistry.hasCustomBlocks();
        boolean hasGlobalBlocks = AdventureBlockLoader.hasAnyWeights();
        if (!hasFactionBlocks && !hasGlobalBlocks) {
            logNonZeroScores(cx, cz, scores);
            return scores;
        }

        ChunkAccess targetChunk = chunkAccess;
        if (targetChunk == null) {
            targetChunk = level.getChunkSource().getChunkNow(cx, cz);
        }
        if (targetChunk == null) {
            logNonZeroScores(cx, cz, scores);
            return scores;
        }

        LevelChunkSection[] sections = targetChunk.getSections();
        if (sections == null || sections.length == 0) {
            logNonZeroScores(cx, cz, scores);
            return scores;
        }

        int defaultAdventureIdx = FactionRegistry.DEFAULT_ADVENTURE != null
                ? FactionRegistry.DEFAULT_ADVENTURE.index()
                : -1;

        for (LevelChunkSection section : sections) {
            if (section == null || section.hasOnlyAir()) {
                continue;
            }

            // 调色板预过滤：无任何派系方块或全局冒险方块的 Section 纳秒级跳过
            if (!section.maybeHas(state ->
                    (hasFactionBlocks && FactionRegistry.isAnyFactionBlock(state)) ||
                    (hasGlobalBlocks && AdventureBlockLoader.hasWeight(state)))) {
                continue;
            }

            for (int ly = 0; ly < 16; ly++) {
                for (int lz = 0; lz < 16; lz++) {
                    for (int lx = 0; lx < 16; lx++) {
                        BlockState state = section.getBlockState(lx, ly, lz);
                        if (state.isAir()) continue;
                        Block block = state.getBlock();

                        boolean matchedFaction = false;
                        if (hasFactionBlocks) {
                            for (FactionDefinition faction : FactionRegistry.getAllFactions()) {
                                double w = faction.getBlockWeight(block);
                                if (w > 0.0) {
                                    scores[faction.index()] += (float) w;
                                    matchedFaction = true;
                                }
                            }
                        }

                        // 若方块未在特定派系中配置，回退读取全局 adventure_blocks 权重并归入默认敌对派系
                        if (!matchedFaction && hasGlobalBlocks && defaultAdventureIdx > 0 && defaultAdventureIdx < scores.length) {
                            double gw = AdventureBlockLoader.getWeight(block);
                            if (gw > 0.0) {
                                scores[defaultAdventureIdx] += (float) gw;
                            }
                        }
                    }
                }
            }
        }

        logNonZeroScores(cx, cz, scores);
        return scores;
    }

    /**
     * 判断区块是否存在非文明的敌对危险分。
     * 只有危险分 ≥ 0.5 时才认定为威胁区块，杜绝微小浮点误差形成泛滥导线。
     */
    public static boolean hasDangerScore(float[] scores) {
        if (scores == null || scores.length <= 1) return false;
        for (int i = 1; i < scores.length; i++) {
            if (scores[i] >= 0.5f) {
                return true;
            }
        }
        return false;
    }

    private static void logNonZeroScores(int cx, int cz, float[] scores) {
        StringBuilder sb = null;
        for (int i = 0; i < scores.length; i++) {
            if (scores[i] >= 0.1f) {
                if (sb == null) sb = new StringBuilder();
                else sb.append(", ");
                FactionDefinition f = FactionRegistry.getByIndex((byte) i);
                sb.append(f != null ? f.id().toString() : ("idx_" + i))
                  .append("=")
                  .append(String.format("%.1f", scores[i]));
            }
        }
        if (sb != null) {
            CivilAdventureMod.LOGGER.debug("[civil_adventure][Step 3/ChunkScan] 区块 [{}, {}] 扫描分值: [{}]", cx, cz, sb);
        }
    }

    /** 兼容旧版单一分数查询 */
    public static double scanChunk(ServerLevel level, int cx, int cz) {
        float[] scores = scanChunkFactions(level, cx, cz);
        return scores.length > 1 ? scores[1] : 0.0;
    }
}
