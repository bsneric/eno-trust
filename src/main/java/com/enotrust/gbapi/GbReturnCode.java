package com.enotrust.gbapi;

import java.util.Map;

/**
 * 国标五位返回码（NDI—TR—2025—05 附录 C 规范性 + 附录 D 资料性）。
 *
 * <p>类别：10000 成功；11*** 请求参数错误；12*** 系统级错误；13*** 业务错误。
 * 附录 D 只给了 15 个码，其余按类别归类。本类不发明新码，超出附录 D 的用 13000 未知错误。</p>
 *
 * <p>注意附录 E 的 JSON 报文示例字段名是 status/msg，而附录 A.2/B.2 参数表写的是 code/message。
 * 这是标准文本自相矛盾，本项目响应同时输出两组键，由 {@link GbResponse} 处理。</p>
 */
public final class GbReturnCode {

    public static final String SUCCESS = "10000";

    // 11*** 请求参数错误
    public static final String EMPTY_BODY = "11001";
    public static final String FORMAT_ERROR = "11003";
    public static final String LENGTH_EXCEEDED = "11004";
    public static final String REQUIRED_EMPTY = "11005";

    // 12*** 系统级错误（鉴权 / 配额 / 证书 / 服务）
    public static final String BAD_AUTH_CODE = "12001";
    public static final String AUTH_CODE_EXPIRED = "12002";
    public static final String IP_NOT_ALLOWED = "12003";
    public static final String INTERFACE_UNAVAILABLE = "12005";
    public static final String CALL_TOTAL_EXCEEDED = "12006";
    public static final String CALL_APPLIED_EXCEEDED = "12007";
    public static final String CALL_DAILY_EXCEEDED = "12008";
    public static final String CERT_INVALID = "12009";
    public static final String SERVICE_BUSY = "12010";

    // 13*** 业务错误
    public static final String UNKNOWN = "13000";

    private static final Map<String, String> MESSAGES = Map.ofEntries(
            Map.entry(SUCCESS, "请求成功"),
            Map.entry(EMPTY_BODY, "请求数据包为空"),
            Map.entry(FORMAT_ERROR, "请求参数格式错误"),
            Map.entry(LENGTH_EXCEEDED, "请求参数长度超出规定范围"),
            Map.entry(REQUIRED_EMPTY, "必填参数为空"),
            Map.entry(BAD_AUTH_CODE, "错误的请求授权码"),
            Map.entry(AUTH_CODE_EXPIRED, "请求授权码已过期"),
            Map.entry(IP_NOT_ALLOWED, "该 IP 未在授权白名单内，禁止访问"),
            Map.entry(INTERFACE_UNAVAILABLE, "接口暂不可用"),
            Map.entry(CALL_TOTAL_EXCEEDED, "接口调用总次数超出最大限制"),
            Map.entry(CALL_APPLIED_EXCEEDED, "接口调用次数超出申请方申请的调用次数"),
            Map.entry(CALL_DAILY_EXCEEDED, "接口调用次数超出单日最大调用次数限制"),
            Map.entry(CERT_INVALID, "数字证书已失效"),
            Map.entry(SERVICE_BUSY, "服务繁忙，稍后访问"),
            Map.entry(UNKNOWN, "未知错误")
    );

    private GbReturnCode() {
    }

    /** 附录 D 定义的描述；未定义码返回"未知错误"。 */
    public static String message(String code) {
        return MESSAGES.getOrDefault(code, "未知错误");
    }

    public static boolean isSuccess(String code) {
        return SUCCESS.equals(code);
    }

    /** 返回码类别（附录 C），用于日志与报告归类。 */
    public static String category(String code) {
        if (code == null) {
            return "非法返回码";
        }
        if (SUCCESS.equals(code)) {
            return "请求成功";
        }
        if (code.startsWith("11")) {
            return "请求参数错误";
        }
        if (code.startsWith("12")) {
            return "系统级别错误";
        }
        if (code.startsWith("13")) {
            return "业务错误";
        }
        return "非法返回码";
    }
}
