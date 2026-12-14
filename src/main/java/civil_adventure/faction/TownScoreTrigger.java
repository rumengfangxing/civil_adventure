package civil_adventure.faction;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;

/**
 * 敌对城镇分数变动触发器（例如指定 ID 或记分板 Tag 生物死亡时对城镇分数执行 + / - / * / /）。
 */
public record TownScoreTrigger(
        String matchType,
        String matchValue,
        String operator,
        float operand,
        double radiusBlocks
) {
    public boolean matches(LivingEntity entity) {
        if (entity == null || matchValue == null || matchValue.isEmpty()) return false;
        if ("scoreboard_tag".equalsIgnoreCase(matchType) || "tag".equalsIgnoreCase(matchType)) {
            return entity.getTags().contains(matchValue);
        }
        if ("entity_tag".equalsIgnoreCase(matchType)) {
            String raw = matchValue.startsWith("#") ? matchValue.substring(1) : matchValue;
            TagKey<EntityType<?>> key = TagKey.create(Registries.ENTITY_TYPE, new ResourceLocation(raw));
            return entity.getType().is(key);
        }
        ResourceLocation key = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
        return key != null && key.toString().equals(matchValue);
    }

    public float apply(float currentScore) {
        return applyOp(currentScore, operator, operand);
    }

    public static float applyOp(float currentScore, String op, float operand) {
        if (op == null) return currentScore;
        float result = switch (op.trim().toLowerCase()) {
            case "+", "add" -> currentScore + operand;
            case "-", "sub", "subtract" -> currentScore - operand;
            case "*", "mul", "multiply" -> currentScore * operand;
            case "/", "div", "divide" -> (Math.abs(operand) < 1e-6f) ? currentScore : (currentScore / operand);
            case "=", "set" -> operand;
            default -> currentScore;
        };
        return Math.max(0.0f, result);
    }
}
