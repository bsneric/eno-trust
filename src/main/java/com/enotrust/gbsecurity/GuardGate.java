package com.enotrust.gbsecurity;

import com.enotrust.gbapi.GbResponse;
import jakarta.ws.rs.core.Response;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 管理面接口的角色闸门（薄封装）。
 *
 * <p>各控制器只需两行：</p>
 * <pre>
 * Response denied = GuardGate.require(SecurityAction.IDENTITY_CLOSE, opId, opToken);
 * if (denied != null) return denied;
 * </pre>
 *
 * <p>拒绝一律 HTTP 403 + 国标返回码，并在 body.data 里给出层/动作/角色，
 * 让"被谁拦下、按哪条规则拦下"可核对，而不是一句笼统的 403。</p>
 */
public final class GuardGate {

    private GuardGate() {
    }

    /** 通过返回 null；拒绝返回 403 响应。 */
    public static Response require(SecurityAction action, String operatorId, String token) {
        return toResponse(GbSecurityGuard.shared().checkOperator(action, operatorId, token));
    }

    public static Response toResponse(GbSecurityGuard.Decision d) {
        if (d.allowed()) {
            return null;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("layer", d.layer());
        data.put("action", d.action());
        data.put("role", d.role());
        data.put("principal", d.principal());
        data.put("enforced", d.enforced());
        return Response.status(Response.Status.FORBIDDEN)
                .entity(GbResponse.data(d.code(), d.detail(), data, null, null)).build();
    }
}
