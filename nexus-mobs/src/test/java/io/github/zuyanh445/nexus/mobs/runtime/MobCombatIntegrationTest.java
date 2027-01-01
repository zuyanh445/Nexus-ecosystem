package io.github.zuyanh445.nexus.mobs.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.zuyanh445.nexus.api.combat.CombatApi;
import io.github.zuyanh445.nexus.api.combat.DamageMitigationMode;
import io.github.zuyanh445.nexus.api.combat.DamageRequest;
import io.github.zuyanh445.nexus.api.combat.DamageResult;
import io.github.zuyanh445.nexus.api.combat.DamageType;
import io.github.zuyanh445.nexus.api.combat.Penetration;
import io.github.zuyanh445.nexus.mobs.support.FakeCombatApi;
import io.github.zuyanh445.nexus.mobs.support.MobTestSupport;
import io.github.zuyanh445.nexus.mobs.support.TestNexusApi;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class MobCombatIntegrationTest {

    @Test
    void routeAttackIsDisabledWhenCombatServiceIsAbsentOrClosed() {
        TestNexusApi api = new TestNexusApi();
        FakeCombatApi combat = new FakeCombatApi();
        MobCombatIntegration integration =
                new MobCombatIntegration(api, MobTestSupport.silentLogger());
        UUID mob = UUID.randomUUID();
        UUID target = UUID.randomUUID();

        assertFalse(integration.routeAttack(mob, target, 5.0));
        var registration = api.registry().register(CombatApi.SERVICE_KEY, combat);
        integration.close();
        assertFalse(integration.routeAttack(mob, target, 5.0));
        assertTrue(combat.appliedRequests().isEmpty());
        registration.close();
    }

    @Test
    void routeAttackSubmitsOneExplicitPaperVanillaDamageRequest() {
        TestNexusApi api = new TestNexusApi();
        FakeCombatApi combat = new FakeCombatApi();
        api.registry().register(CombatApi.SERVICE_KEY, combat);
        MobCombatIntegration integration =
                new MobCombatIntegration(api, MobTestSupport.silentLogger());
        UUID mob = UUID.randomUUID();
        UUID target = UUID.randomUUID();
        try {
            assertTrue(integration.routeAttack(mob, target, 4.5));
            var requests = combat.appliedRequests();
            assertEquals(1, requests.size());
            DamageRequest request = requests.get(0);
            assertNotNull(request.requestId());
            assertNull(request.sourceActorId());
            assertEquals(mob, request.sourceEntityId());
            assertEquals("nexus:mobs", request.sourceModule());
            assertEquals(target, request.targetId());
            assertEquals(DamageType.PHYSICAL, request.damageType());
            assertEquals(4.5, request.baseAmount());
            assertEquals(DamageRequest.DEFAULT_PROFILE_ID, request.profileId());
            assertTrue(request.context().isEmpty());
            assertEquals(DamageMitigationMode.PAPER_VANILLA, request.mitigationMode());
            assertEquals(Penetration.NONE, request.penetration());
            assertNull(request.critical());

            int before = combat.appliedRequests().size();
            assertFalse(integration.routeAttack(mob, target, 0.0));
            assertFalse(integration.routeAttack(mob, target, -1.0));
            assertFalse(integration.routeAttack(mob, target, Double.NaN));
            assertFalse(integration.routeAttack(mob, target, Double.POSITIVE_INFINITY));
            assertFalse(integration.routeAttack(
                    mob, target, DamageRequest.MAX_BASE_AMOUNT + 0.1));
            assertFalse(integration.routeAttack(mob, mob, 5.0));
            assertFalse(integration.routeAttack(null, target, 5.0));
            assertFalse(integration.routeAttack(mob, null, 5.0));
            assertEquals(before, combat.appliedRequests().size());
        } finally {
            integration.close();
        }
    }

    @Test
    void routeAttackLeavesVanillaPathOnImmediatelyCompletedFailureResult() {
        TestNexusApi api = new TestNexusApi();
        FakeCombatApi combat = new FakeCombatApi();
        api.registry().register(CombatApi.SERVICE_KEY, combat);
        MobCombatIntegration integration =
                new MobCombatIntegration(api, MobTestSupport.silentLogger());
        UUID mob = UUID.randomUUID();
        UUID target = UUID.randomUUID();
        try {
            combat.immediateStatus = DamageResult.Status.FAILED;
            assertFalse(integration.routeAttack(mob, target, 5.0));
            assertNotNull(combat.appliedRequests().get(combat.appliedRequests().size() - 1));

            combat.immediateStatus = DamageResult.Status.VETOED;
            assertTrue(integration.routeAttack(mob, target, 5.0));

            combat.immediateStatus = DamageResult.Status.APPLIED;
            assertTrue(integration.routeAttack(mob, target, 5.0));
        } finally {
            integration.close();
        }
    }

    @Test
    void routeAttackLeavesVanillaPathOnImmediateCombatFailure() {
        TestNexusApi api = new TestNexusApi();
        FakeCombatApi combat = new FakeCombatApi();
        api.registry().register(CombatApi.SERVICE_KEY, combat);
        MobCombatIntegration integration =
                new MobCombatIntegration(api, MobTestSupport.silentLogger());
        UUID mob = UUID.randomUUID();
        UUID target = UUID.randomUUID();
        try {
            combat.immediateExceptional = true;
            assertFalse(integration.routeAttack(mob, target, 5.0));
            combat.immediateExceptional = false;
            combat.applyThrow = new IllegalStateException("combat unavailable");
            assertFalse(integration.routeAttack(mob, target, 5.0));
        } finally {
            integration.close();
        }
    }
}
