package com.enotrust.validation.rule;

import jakarta.json.JsonObject;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.validator.spi.ValidationResult;
import org.eclipse.edc.validator.spi.Violation;

import static org.eclipse.edc.connector.controlplane.asset.spi.domain.Asset.EDC_ASSET_DATA_ADDRESS;
import static org.eclipse.edc.spi.constants.CoreConstants.EDC_NAMESPACE;
import static org.eclipse.edc.validator.spi.Violation.violation;

/**
 * 校验 dataAddress 中 baseUrl 的协议是否合法。
 * 当前规则：只允许 HTTPS 协议。
 */
public class UrlProtocolRule implements BusinessRule {

    private static final String BASE_URL_KEY = EDC_NAMESPACE + "baseUrl";
    private final Monitor monitor;

    public UrlProtocolRule(Monitor monitor) {
        this.monitor = monitor;
    }

    @Override
    public ValidationResult validate(JsonObject expanded) {
        var dataAddressArr = expanded.getJsonArray(EDC_ASSET_DATA_ADDRESS);
        if (dataAddressArr == null || dataAddressArr.isEmpty()) {
            return ValidationResult.success();
        }

        var dataAddress = dataAddressArr.getJsonObject(0);
        var baseUrlArr = dataAddress.getJsonArray(BASE_URL_KEY);
        if (baseUrlArr == null || baseUrlArr.isEmpty()) {
            return ValidationResult.success();
        }

        var baseUrlValue = baseUrlArr.getJsonObject(0).getString("@value", "");
        if (baseUrlValue.isBlank()) {
            return ValidationResult.success();
        }

        if (!baseUrlValue.startsWith("https://")) {
            monitor.warning("Asset validation: baseUrl protocol is not HTTPS: " + baseUrlValue);
            return ValidationResult.failure(violation(
                    "数据源 URL 必须使用 HTTPS 协议",
                    BASE_URL_KEY,
                    baseUrlValue
            ));
        }

        return ValidationResult.success();
    }
}
