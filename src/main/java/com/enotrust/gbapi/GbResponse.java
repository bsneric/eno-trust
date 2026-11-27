package com.enotrust.gbapi;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 国标统一响应包装。
 *
 * <p>标准正文附录 A.2 / B.2 写 code/message，附录 E 示例写 status/msg。
 * 本项目同时输出两组键（值相同），让两种读法的客户端都能工作，
 * 并在报告里把这条记为标准文本矛盾。目录接口用 4 位 code（附录 A），
 * 数据接口用 5 位 code（附录 B/C）——由 {@link #catalog} / {@link #data} 分别构造。</p>
 */
public final class GbResponse {

    private GbResponse() {
    }

    /** 目录接口响应（附录 A.2）：code 4 位，data 内嵌 total/resultData。 */
    public static Map<String, Object> catalog(String code, String message, Object data) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", code);
        m.put("message", message);
        m.put("status", code);
        m.put("msg", message);
        m.put("data", data == null ? new LinkedHashMap<>() : data);
        return m;
    }

    /** 数据接口响应（附录 B.2）：code 5 位，带原始响应头与报文。 */
    public static Map<String, Object> data(String code, String message, Object data,
                                           Object header, Object body) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", code);
        m.put("message", message);
        m.put("status", code);
        m.put("msg", message);
        m.put("data", data == null ? new LinkedHashMap<>() : data);
        m.put("header", header == null ? Map.of() : header);
        m.put("body", body);
        return m;
    }

    /** 失败响应（不带原始 header/body 的简化场景）。 */
    public static Map<String, Object> error(String code, String detail) {
        return data(code, detail == null ? GbReturnCode.message(code) : detail, null, null, null);
    }

    /** 参数校验失败：附上错误原因与返回码类别，便于抓包检查项定位。 */
    public static Map<String, Object> validationError(String code, String detail) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("reason", detail);
        d.put("category", GbReturnCode.category(code));
        return error(code, detail, d);
    }

    private static Map<String, Object> error(String code, String message, Object data) {
        Map<String, Object> m = data(code, message, data, null, null);
        return m;
    }
}
