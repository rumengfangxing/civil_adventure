package civil_adventure.siege.probe;

import civil_adventure.faction.FactionDefinition;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;

import java.util.List;

/**
 * 兵力态势探针：统计领地内己方阵营生物与入侵者（玩家+敌意生物）的兵力比例。
 */
public class ForceBalanceProbe implements SpatialProbe {

    public static final String TYPE = "force_balance_probe";

    @Override
    public String getType() {
        return TYPE;
    }

    @Override
    public ProbeResult execute(String probeId, ProbeContext context) {
        ProbeResult result = new ProbeResult(probeId);
        BlockPos center = context.epicenter();
        double radius = context.getDouble("radius_blocks", 48.0);

        AABB box = new AABB(center).inflate(radius);
        List<LivingEntity> livingEntities = context.level().getEntitiesOfClass(LivingEntity.class, box, LivingEntity::isAlive);

        FactionDefinition faction = (context.cluster() != null) ? context.cluster().getDominantFaction() : null;

        int allies = 0;
        int enemies = 0;

        for (LivingEntity entity : livingEntities) {
            if (entity instanceof Player player) {
                if (!player.isSpectator() && !player.isCreative()) {
                    enemies++;
                }
            } else if (faction != null && faction.isWhitelistedEntity(entity)) {
                allies++;
            } else {
                // 如果生物仇恨锁定了友方生物或玩家，计为中立/第三方威胁
                if (entity.getLastHurtByMob() != null || (entity instanceof net.minecraft.world.entity.Mob mob && mob.isAggressive())) {
                    enemies++;
                }
            }
        }

        result.put("allies_alive", allies);
        result.put("enemies_alive", enemies);
        double ratio = (allies == 0) ? (enemies > 0 ? 999.0 : 0.0) : ((double) enemies / allies);
        result.put("force_ratio", ratio);

        return result;
    }
}
