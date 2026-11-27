package cn.tolim.cuckoo4j.core.registry;

import cn.tolim.cuckoo4j.contract.Modality;
import cn.tolim.cuckoo4j.contract.capability.ModelCapabilities;
import cn.tolim.cuckoo4j.contract.provider.MediaProvider;
import cn.tolim.cuckoo4j.core.TestModels;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DefaultProviderRegistryTest {

    @Test
    void indexesProvidersAndModalities() {
        DefaultProviderRegistry registry = new DefaultProviderRegistry();
        registry.register(TestModels.provider("alpha",
                TestModels.video("alpha", "v1", 15, false),
                TestModels.audio("alpha", "a1", 30)));
        registry.register(TestModels.provider("beta", TestModels.image("beta", "i1")));

        assertEquals(2, registry.providers().size());
        assertEquals(1, registry.byModality(Modality.VIDEO).size());
        assertEquals(1, registry.byModality(Modality.IMAGE).size());
        assertEquals(1, registry.byModality(Modality.AUDIO).size());
        assertTrue(registry.find("alpha", "v1").isPresent());
        assertEquals("alpha", registry.findProviderForModel("v1").orElseThrow().providerId());
        assertTrue(registry.find("alpha", "missing").isEmpty());
    }

    @Test
    void rejectsDuplicateProvider() {
        DefaultProviderRegistry registry = new DefaultProviderRegistry();
        registry.register(TestModels.provider("alpha", TestModels.video("alpha", "v1", 15, false)));

        assertThrows(IllegalArgumentException.class,
                () -> registry.register(TestModels.provider("alpha",
                        TestModels.video("alpha", "v2", 15, false))));
    }

    @Test
    void rejectsDuplicateModelWithinAndAcrossRegistration() {
        DefaultProviderRegistry registry = new DefaultProviderRegistry();
        ModelCapabilities duplicate = TestModels.video("alpha", "v1", 15, false);
        assertThrows(IllegalArgumentException.class,
                () -> registry.register(TestModels.provider("alpha", duplicate, duplicate)));

        registry.register(TestModels.provider("beta", TestModels.video("beta", "b1", 15, false)));
        assertThrows(IllegalArgumentException.class,
                () -> registry.register(TestModels.provider("beta",
                        TestModels.video("beta", "b1", 30, false))));
    }

    @Test
    void rejectsMismatchedProviderId() {
        DefaultProviderRegistry registry = new DefaultProviderRegistry();
        MediaProvider provider = TestModels.provider("alpha",
                TestModels.video("other", "v1", 15, false));

        assertThrows(IllegalArgumentException.class, () -> registry.register(provider));
    }
}