package kz.stroycheck.design.provider;

import jakarta.annotation.PostConstruct;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import kz.stroycheck.design.config.DesignProperties;
import kz.stroycheck.design.entity.DesignPlan;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Picks the image provider of a plan. In STUB mode every plan gets the stub: nothing paid can be called.
 */
@Slf4j
@Component
public class DesignImageProviderRegistry {

    private final DesignProperties properties;
    private final Map<String, DesignImageProvider> byId;

    public DesignImageProviderRegistry(DesignProperties properties, List<DesignImageProvider> providers) {
        this.properties = properties;
        this.byId = providers.stream().collect(Collectors.toMap(DesignImageProvider::id, Function.identity()));
    }

    @PostConstruct
    void logSetup() {
        if (properties.getProviderMode() == DesignProperties.ProviderMode.STUB) {
            log.info("Design generation runs in STUB mode: no external image providers are called");
            return;
        }
        log.info(
                "Design generation runs in REAL mode: FREE={}, PRO={}",
                properties.getProviders().getFree(),
                properties.getProviders().getPro());
        for (DesignPlan plan : DesignPlan.values()) {
            String id = configuredId(plan);
            if (!byId.containsKey(id)) {
                log.error("Design provider '{}' of the plan {} does not exist, generations will fail", id, plan);
            }
        }
    }

    /** @throws IllegalStateException when the configured provider does not exist */
    public DesignImageProvider forPlan(DesignPlan plan) {
        String id = properties.getProviderMode() == DesignProperties.ProviderMode.STUB
                ? StubDesignImageProvider.ID
                : configuredId(plan);
        DesignImageProvider provider = byId.get(id);
        if (provider == null) {
            throw new IllegalStateException("Unknown design image provider: " + id);
        }
        return provider;
    }

    private String configuredId(DesignPlan plan) {
        return plan == DesignPlan.PRO
                ? properties.getProviders().getPro()
                : properties.getProviders().getFree();
    }
}
