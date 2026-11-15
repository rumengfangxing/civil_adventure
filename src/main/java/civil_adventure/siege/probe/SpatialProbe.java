package civil_adventure.siege.probe;

/**
 * 空间与地缘探针接口：接受执行上下文，返回测量结果集。
 */
public interface SpatialProbe {

    /**
     * 探针类型标识符，例如 "suppressor_probe", "player_threat_probe"
     */
    String getType();

    /**
     * 执行感知测量
     */
    ProbeResult execute(String probeId, ProbeContext context);
}
