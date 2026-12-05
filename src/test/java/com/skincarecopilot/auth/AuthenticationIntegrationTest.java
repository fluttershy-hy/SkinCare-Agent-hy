package com.skincarecopilot.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"SKINCARE_RERANK_AUTO=false", "SKINCARE_BOOK_TEXT_DIR=/tmp/no-skincare-books", "SKINCARE_BOOK_VECTOR_DIR=/tmp/no-skincare-vectors", "spring.datasource.url=jdbc:h2:mem:auth-test;DB_CLOSE_DELAY=-1"})
@AutoConfigureMockMvc
class AuthenticationIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Test void loginCsrfAndOwnershipAreEnforced() throws Exception {
        mvc.perform(get("/api/chat/sessions").param("userId","other")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/register").contentType("application/json").content("{\"username\":\"alice\",\"password\":\"a-good-password\"}"))
                .andExpect(status().isForbidden());
        var csrf = mvc.perform(get("/api/auth/csrf")).andExpect(status().isOk()).andReturn();
        Cookie cookie = csrf.getResponse().getCookie("XSRF-TOKEN");
        String token = json.readTree(csrf.getResponse().getContentAsString()).path("token").asText();
        var registered = mvc.perform(post("/api/auth/register").cookie(cookie).header("X-XSRF-TOKEN",token)
                .contentType("application/json").content("{\"username\":\"alice\",\"password\":\"a-good-password\"}"))
                .andExpect(status().isOk()).andReturn();
        String id = json.readTree(registered.getResponse().getContentAsString()).path("userId").asText();
        var session = (MockHttpSession) registered.getRequest().getSession(false);
        String hash = jdbc.queryForObject("SELECT password_hash FROM app_account WHERE user_id=?", String.class, id);
        assertNotEquals("a-good-password", hash);
        mvc.perform(get("/api/chat/sessions").session(session).param("userId",id)).andExpect(status().isOk());
        mvc.perform(get("/api/chat/sessions").session(session).param("userId","other")).andExpect(status().isForbidden());
        mvc.perform(get("/api/profiles/other").session(session)).andExpect(status().isForbidden());
        mvc.perform(get("/api/acne/photo/1").session(session).param("userId","other").param("sessionId","s1")).andExpect(status().isForbidden());
        mvc.perform(post("/api/chat").session(session).cookie(cookie).header("X-XSRF-TOKEN",token).contentType("application/json")
                .content("{\"userId\":\"other\",\"sessionId\":\"s1\",\"message\":\"你好\"}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/auth/logout").session(session).cookie(cookie).header("X-XSRF-TOKEN",token)).andExpect(status().isOk());
        mvc.perform(get("/api/chat/sessions").param("userId",id)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/login").cookie(cookie).header("X-XSRF-TOKEN", token).contentType("application/json")
                .content("{\"username\":\"alice\",\"password\":\"incorrect-password\"}")).andExpect(status().isUnauthorized());
        var loggedIn = mvc.perform(post("/api/auth/login").cookie(cookie).header("X-XSRF-TOKEN", token).contentType("application/json")
                .content("{\"username\":\"alice\",\"password\":\"a-good-password\"}")).andExpect(status().isOk()).andReturn();
        assertEquals(id, json.readTree(loggedIn.getResponse().getContentAsString()).path("userId").asText());
    }
}
