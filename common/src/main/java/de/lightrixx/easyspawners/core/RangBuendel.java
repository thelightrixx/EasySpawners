package de.lightrixx.easyspawners.core;

import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

public final class RangBuendel {
    private RangBuendel() {}

    public static boolean erlaubt(
            String permission, Map<String, List<String>> buendel, Predicate<String> direkt) {
        if (direkt.test(permission)) {
            return true;
        }
        for (var gruppe : buendel.entrySet()) {
            if (!direkt.test("easyspawners." + gruppe.getKey())) continue;
            for (String node : gruppe.getValue()) {
                if (node.equals(permission)
                        || (node.endsWith(".*")
                                && permission.startsWith(node.substring(0, node.length() - 1)))) {
                    return true;
                }
            }
        }
        return false;
    }
}
