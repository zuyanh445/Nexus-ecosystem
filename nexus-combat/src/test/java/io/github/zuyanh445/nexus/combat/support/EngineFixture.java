package io.github.zuyanh445.nexus.combat.support;

import io.github.zuyanh445.nexus.combat.engine.CombatEngine;
import io.github.zuyanh445.nexus.combat.engine.CombatLimits;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Small Paper-free combat engine fixture with a fake adapter and test event bus. */
public final class EngineFixture implements AutoCloseable {

    public final TestEventBus events = new TestEventBus();
    public final FakeTargetAdapter adapter = new FakeTargetAdapter();
    public final CombatEngine engine;

    public EngineFixture() {
        this(CombatLimits.defaults());
    }

    public EngineFixture(CombatLimits limits) {
        Logger logger = Logger.getAnonymousLogger();
        logger.setLevel(Level.OFF);
        this.engine = new CombatEngine(events, logger, adapter, limits);
    }

    @Override
    public void close() {
        engine.close();
    }
}
