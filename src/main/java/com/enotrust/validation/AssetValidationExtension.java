package com.enotrust.validation;

import com.enotrust.validation.rule.BusinessRule;
import com.enotrust.validation.rule.UrlProtocolRule;
import org.eclipse.edc.runtime.metamodel.annotation.Inject;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.spi.system.ServiceExtensionContext;
import org.eclipse.edc.validator.spi.ValidationResult;
import org.eclipse.edc.validator.spi.Validator;
import org.eclipse.edc.validator.spi.JsonObjectValidatorRegistry;

import jakarta.json.JsonObject;
import java.util.ArrayList;
import java.util.List;

import static org.eclipse.edc.connector.controlplane.asset.spi.domain.Asset.EDC_ASSET_TYPE;

/**
 * 资产校验扩展。在创建资产时执行自定义业务规则校验。
 * 如需增加新的规则，在 {@link #collectRules} 中添加即可。
 */
public class AssetValidationExtension implements ServiceExtension {

    @Inject
    private JsonObjectValidatorRegistry validatorRegistry;

    private Monitor monitor;
    private List<BusinessRule> rules;

    @Override
    public void initialize(ServiceExtensionContext context) {
        this.monitor = context.getMonitor();

        collectRules();

        validatorRegistry.register(EDC_ASSET_TYPE, new AssetBusinessRuleValidator());

        monitor.info("AssetValidationExtension 已启动，已注册 " + rules.size() + " 条业务规则");
    }

    /**
     * 在此方法中收集需要执行的业务规则。
     * 增加新规则只需 new XXXRule(monitor) 添加到列表。
     */
    private void collectRules() {
        rules = new ArrayList<>();
        rules.add(new UrlProtocolRule(monitor));
        // 在此追加新的业务规则：
        // rules.add(new DomainWhitelistRule(monitor));
        // rules.add(new DataTypeRule(monitor));
    }

    /**
     * 将业务规则链适配为 EDC 的 Validator 接口。
     */
    private class AssetBusinessRuleValidator implements Validator<JsonObject> {
        @Override
        public ValidationResult validate(JsonObject input) {
            ValidationResult result = ValidationResult.success();

            for (BusinessRule rule : rules) {
                result = result.merge(rule.validate(input));
                if (result.failed()) {
                    monitor.warning("业务规则校验未通过: " + rule.getClass().getSimpleName());
                }
            }

            return result;
        }
    }
}
