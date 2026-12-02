package com.intelligentallocator.util;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** The caller's address, for throttling and the audit trail. X-Forwarded-For is trusted only when the deployment says a proxy sets it. */
public final class ClientInfo {
    private ClientInfo() {}
    private static volatile boolean trustProxy = false;

    public static void configure(boolean trustedProxy) { trustProxy = trustedProxy; }

    public static HttpServletRequest currentRequest() {
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        return attrs instanceof ServletRequestAttributes s ? s.getRequest() : null;
    }

    public static String ip() {
        HttpServletRequest r = currentRequest();
        return r == null ? null : ip(r);
    }

    public static String ip(HttpServletRequest request) {
        if (trustProxy) {
            String forwarded = request.getHeader("X-Forwarded-For");
            if (forwarded != null && !forwarded.isBlank()) {
                String first = forwarded.split(",")[0].trim();      // the proxy REPLACES the header, so the first entry is the real client
                if (!first.isEmpty() && first.length() <= 64) return first;
            }
        }
        String addr = request.getRemoteAddr();
        return addr == null ? "unknown" : addr;
    }
}
