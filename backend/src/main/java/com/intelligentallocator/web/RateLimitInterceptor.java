package com.intelligentallocator.web;

import com.intelligentallocator.config.AppProperties;
import com.intelligentallocator.exception.ApiException;
import com.intelligentallocator.security.AuthUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

@Component
public class RateLimitInterceptor implements HandlerInterceptor {
    private final RateLimiter limiter;
    private final AppProperties props;

    public RateLimitInterceptor(RateLimiter limiter, AppProperties props) {
        this.limiter = limiter;
        this.props = props;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!props.rateLimitEnabled() || !(handler instanceof HandlerMethod hm)) return true;
        RateLimit rl = AnnotatedElementUtils.findMergedAnnotation(hm.getMethod(), RateLimit.class);
        if (rl == null) rl = AnnotatedElementUtils.findMergedAnnotation(hm.getBeanType(), RateLimit.class);
        if (rl == null) return true;
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof AuthUser user)) return true;     // the security layer has already answered 401
        int wait = limiter.allow(rl.value(), user.id(), rl.perMinute());
        if (wait > 0) {
            throw ApiException.tooMany("You are sending requests too quickly. Please wait a moment and try again.").header("Retry-After", String.valueOf(wait + 1));
        }
        return true;
    }
}
