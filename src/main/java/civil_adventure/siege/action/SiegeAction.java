package civil_adventure.siege.action;

/**
 * 攻城与领地演进动作接口：执行具体的动作碎片逻辑。
 */
public interface SiegeAction {

    /**
     * 动作类型标识符，例如 "sound", "spawn_mobs", "place_structure"
     */
    String getType();

    /**
     * 执行动作逻辑
     */
    void execute(ActionContext ctx);
}
