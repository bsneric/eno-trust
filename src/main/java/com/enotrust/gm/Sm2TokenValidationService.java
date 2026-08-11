package com.enotrust.gm;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jwt.SignedJWT;
import org.eclipse.edc.keys.spi.PublicKeyResolver;
import org.eclipse.edc.spi.iam.ClaimToken;
import org.eclipse.edc.spi.iam.TokenRepresentation;
import org.eclipse.edc.spi.result.AbstractResult;
import org.eclipse.edc.spi.result.Result;
import org.eclipse.edc.token.spi.TokenValidationRule;
import org.eclipse.edc.token.spi.TokenValidationService;

import java.text.ParseException;
import java.util.List;

/**
 * 国密令牌验证服务：替换默认 {@code TokenValidationServiceImpl}。
 * <p>
 * 默认实现用 {@code CryptoConverter.createVerifierFor} 按 key.getAlgorithm() 创建验证器，
 * SM2 公钥（getAlgorithm()="ECDSA"）会被当成 ECDSA 验签（算法不对）。本类验证签名时用
 * {@link SM2JwsVerifier} 实现 SM3withSM2 验签，其余逻辑（ClaimToken 构建、规则校验）与默认一致。
 * </p>
 */
public class Sm2TokenValidationService implements TokenValidationService {

    @Override
    public Result<ClaimToken> validate(TokenRepresentation tokenRepresentation, PublicKeyResolver publicKeyResolver, List<TokenValidationRule> rules) {
        var token = tokenRepresentation.getToken();
        var additional = tokenRepresentation.getAdditional();
        try {
            var signedJwt = SignedJWT.parse(token);
            var publicKeyId = signedJwt.getHeader().getKeyID();
            var publicKeyResult = publicKeyResolver.resolveKey(publicKeyId);
            if (publicKeyResult.failed()) {
                return publicKeyResult.mapFailure();
            }
            var publicKey = publicKeyResult.getContent();
            if (publicKey != null) {
                try {
                    if (!signedJwt.verify(new SM2JwsVerifier(publicKey))) {
                        return Result.failure("JWT signature not valid");
                    }
                } catch (JOSEException e) {
                    return Result.failure("Cannot verify JWT signature: " + e.getMessage());
                }
            }

            var tokenBuilder = ClaimToken.Builder.newInstance();
            signedJwt.getJWTClaimsSet().getClaims().entrySet().stream()
                    .filter(entry -> entry.getValue() != null)
                    .forEach(entry -> tokenBuilder.claim(entry.getKey(), entry.getValue()));
            var claimToken = tokenBuilder.build();

            var errors = rules.stream()
                    .map(rule -> rule.checkRule(claimToken, additional))
                    .reduce(Result::merge)
                    .stream()
                    .filter(AbstractResult::failed)
                    .flatMap(result -> result.getFailureMessages().stream())
                    .toList();
            if (!errors.isEmpty()) {
                return Result.failure(errors);
            }
            return Result.success(claimToken);
        } catch (ParseException e) {
            return Result.failure("Failed to decode token");
        }
    }
}
