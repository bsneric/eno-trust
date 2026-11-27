package com.enotrust.usagecontrol.store;

import com.enotrust.usagecontrol.model.UsageStrategy;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 使用控制策略内存存储。
 *
 * <p>按 contractId + strategyId 分组，保留所有版本；决策时取版本号最大的未终止策略。
 * 版本号用字符串字典序比较——国标未规定版本格式，实际部署应按发行方约定调整。</p>
 */
public class StrategyStore {

    /**
     * 进程内共享实例：策略下发接口与数据交付闸门必须看到同一份策略，
     * 否则 /data 决策时查不到刚下发的策略，会误报"无匹配策略"。
     */
    private static final StrategyStore SHARED = new StrategyStore();

    public static StrategyStore shared() {
        return SHARED;
    }

    private final Map<String, List<UsageStrategy>> strategies = new ConcurrentHashMap<>();

    private static String key(String contractId, String strategyId) {
        return (contractId == null ? "" : contractId) + "::" + (strategyId == null ? "" : strategyId);
    }

    public void put(UsageStrategy strategy) {
        strategies.computeIfAbsent(key(strategy.contractId(), strategy.strategyId()), k -> new ArrayList<>())
                .add(strategy);
    }

    /** 取当前生效版本：未终止 + 版本号最大。 */
    public UsageStrategy active(String contractId, String strategyId) {
        List<UsageStrategy> list = strategies.get(key(contractId, strategyId));
        if (list == null || list.isEmpty()) {
            return null;
        }
        UsageStrategy best = null;
        for (UsageStrategy s : list) {
            if (s.isTerminated()) {
                continue;
            }
            if (best == null || compareVersion(s.version(), best.version()) > 0) {
                best = s;
            }
        }
        return best;
    }

    /** 终止某策略的全部版本（异常中止接口调用）。 */
    public int terminate(String contractId, String strategyId) {
        List<UsageStrategy> list = strategies.get(key(contractId, strategyId));
        if (list == null) {
            return 0;
        }
        int n = 0;
        for (UsageStrategy s : list) {
            if (!s.isTerminated()) {
                s.setTerminated(true);
                n++;
            }
        }
        return n;
    }

    public Collection<UsageStrategy> all() {
        List<UsageStrategy> out = new ArrayList<>();
        strategies.values().forEach(out::addAll);
        return out;
    }

    private static int compareVersion(String a, String b) {
        String x = a == null ? "" : a;
        String y = b == null ? "" : b;
        return x.compareTo(y);
    }
}
