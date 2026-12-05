package com.skincarecopilot.auth;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** 身份来自登录会话，客户端传来的 userId 只能与本人一致。 */
@Component
public class Identity {
    public String current() {
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        if (a == null || !a.isAuthenticated() || "anonymousUser".equals(a.getPrincipal())) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        return a.getName();
    }
    public void require(String userId) {
        if (!current().equals(userId)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "无权访问其他用户的数据");
    }
}
