package com.skincarecopilot.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwords;
    private final Identity identity;
    private final String dummyHash;
    private final HttpSessionSecurityContextRepository contexts = new HttpSessionSecurityContextRepository();
    public AuthController(JdbcTemplate jdbc, PasswordEncoder passwords, Identity identity) { this.jdbc=jdbc; this.passwords=passwords; this.identity=identity; this.dummyHash=passwords.encode(UUID.randomUUID().toString()); }
    @GetMapping("/csrf") public Map<String,String> csrf(CsrfToken token) { return Map.of("token", token.getToken(), "header", token.getHeaderName()); }
    @GetMapping("/session") public Map<String,String> session() { return Map.of("userId", identity.current()); }
    @PostMapping("/register") public Map<String,String> register(@RequestBody Credentials credentials, HttpServletRequest request, HttpServletResponse response) {
        String username = username(credentials);
        String password = credentials.password();
        if (password == null || password.length() < 10 || password.getBytes(StandardCharsets.UTF_8).length > 72) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "密码需至少 10 个字符，UTF-8 不超过 72 字节");
        String userId = "u_" + UUID.randomUUID().toString().replace("-", "");
        try { jdbc.update("INSERT INTO app_account(user_id,username,password_hash) VALUES (?,?,?)", userId, username, passwords.encode(password)); }
        catch (DuplicateKeyException e) { throw new ResponseStatusException(HttpStatus.CONFLICT, "用户名已存在"); }
        signIn(userId, request, response); return Map.of("userId", userId);
    }
    @PostMapping("/login") public Map<String,String> login(@RequestBody Credentials credentials, HttpServletRequest request, HttpServletResponse response) {
        String username = username(credentials);
        if (credentials.password() == null || credentials.password().getBytes(StandardCharsets.UTF_8).length > 72) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "用户名或密码错误");
        List<Account> accounts = jdbc.query("SELECT user_id,password_hash FROM app_account WHERE username=?", (rs,row)->new Account(rs.getString(1),rs.getString(2)), username);
        boolean matches = passwords.matches(credentials.password(), accounts.isEmpty() ? dummyHash : accounts.get(0).hash());
        if (accounts.isEmpty() || !matches) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "用户名或密码错误");
        String id = accounts.get(0).id(); signIn(id,request,response); return Map.of("userId",id);
    }
    @PostMapping("/logout") public void logout(HttpServletRequest request) {
        var session = request.getSession(false); if (session != null) session.invalidate(); SecurityContextHolder.clearContext();
    }
    @ExceptionHandler(ResponseStatusException.class)
    public org.springframework.http.ResponseEntity<Map<String,String>> authError(ResponseStatusException error) {
        return org.springframework.http.ResponseEntity.status(error.getStatusCode()).body(Map.of("error", error.getReason() == null ? "请先登录" : error.getReason()));
    }
    private void signIn(String id, HttpServletRequest request, HttpServletResponse response) {
        var old = request.getSession(false); if (old != null) old.invalidate();
        var context = SecurityContextHolder.createEmptyContext(); context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(id, null, List.of()));
        SecurityContextHolder.setContext(context); contexts.saveContext(context, request, response);
    }
    private String username(Credentials c) {
        if (c == null || c.username() == null || !c.username().matches("[A-Za-z0-9_]{3,40}")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "用户名需为 3～40 位字母、数字或下划线");
        return c.username().toLowerCase(Locale.ROOT);
    }
    private record Account(String id, String hash) { }
    public record Credentials(String username, String password) { }
}
