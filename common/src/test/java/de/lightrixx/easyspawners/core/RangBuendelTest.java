package de.lightrixx.easyspawners.core;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

class RangBuendelTest {
    @Test
    void expandsOnlyAssignedGroupsAndRespectsNodeBoundaries() {
        var bundles =
                Map.of(
                        "team",
                        List.of("easyspawners.admin", "easyspawners.feature.*"),
                        "owner",
                        List.of("easyspawners.*"));
        var granted = Set.of("easyspawners.team");
        assertTrue(RangBuendel.erlaubt("easyspawners.admin", bundles, granted::contains));
        assertTrue(RangBuendel.erlaubt("easyspawners.feature.test", bundles, granted::contains));
        assertFalse(RangBuendel.erlaubt("easyspawners.featurex.test", bundles, granted::contains));
        assertFalse(RangBuendel.erlaubt("easyspawners.mine", bundles, granted::contains));
    }
}
