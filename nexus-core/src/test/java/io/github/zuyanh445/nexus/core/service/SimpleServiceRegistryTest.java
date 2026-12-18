package io.github.zuyanh445.nexus.core.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.zuyanh445.nexus.api.ServiceKey;
import io.github.zuyanh445.nexus.api.ServiceRegistration;
import java.util.NoSuchElementException;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class SimpleServiceRegistryTest {

    private interface Service {
    }

    private record ServiceImpl(String name) implements Service {
    }

    private final ServiceKey<Service> key = ServiceKey.of("nexus", "test", Service.class);

    @Test
    void registersFindsAndRequiresService() {
        SimpleServiceRegistry registry = new SimpleServiceRegistry();
        Service service = new ServiceImpl("one");
        ServiceRegistration registration = registry.register(key, service);
        assertEquals(Optional.of(service), registry.find(key));
        assertEquals(service, registry.require(key));
        registration.close();
        assertTrue(registry.find(key).isEmpty());
        assertThrows(NoSuchElementException.class, () -> registry.require(key));
    }

    @Test
    void rejectsDuplicateIdentifierAndKeepsNewRegistrationOnOldClose() {
        SimpleServiceRegistry registry = new SimpleServiceRegistry();
        Service first = new ServiceImpl("first");
        Service second = new ServiceImpl("second");
        ServiceRegistration firstRegistration = registry.register(key, first);
        assertThrows(IllegalStateException.class, () -> registry.register(key, second));
        firstRegistration.close();
        ServiceRegistration secondRegistration = registry.register(key, second);
        firstRegistration.close();
        assertEquals(second, registry.require(key));
        secondRegistration.close();
        assertTrue(registry.find(key).isEmpty());
    }

    @Test
    void rejectsDuplicateIdentifierAcrossTypes() {
        SimpleServiceRegistry registry = new SimpleServiceRegistry();
        registry.register(key, new ServiceImpl("one"));
        ServiceKey<String> sameIdOtherType = ServiceKey.of("nexus", "test", String.class);
        assertThrows(IllegalStateException.class, () -> registry.register(sameIdOtherType, "value"));
        assertTrue(registry.find(sameIdOtherType).isEmpty());
    }

    @Test
    void closeRejectsNewRegistrationsAndClearsEntries() {
        SimpleServiceRegistry registry = new SimpleServiceRegistry();
        ServiceRegistration registration = registry.register(key, new ServiceImpl("one"));
        registry.close();
        assertTrue(registry.find(key).isEmpty());
        assertThrows(IllegalStateException.class, () -> registry.register(key, new ServiceImpl("two")));
        registration.close();
        assertFalse(registry.find(key).isPresent());
    }

    @Test
    void validatesKeyNames() {
        assertThrows(IllegalArgumentException.class, () -> ServiceKey.of("Nexus", "test", Service.class));
        assertThrows(IllegalArgumentException.class, () -> ServiceKey.of("nexus", "bad_key", Service.class));
        assertEquals("nexus:test", key.id());
    }
}
