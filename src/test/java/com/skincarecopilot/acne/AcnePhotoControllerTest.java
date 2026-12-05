package com.skincarecopilot.acne;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(AcnePhotoController.class)
@org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc(addFilters = false)
class AcnePhotoControllerTest {
    @MockitoBean com.skincarecopilot.auth.Identity identity;
    @Autowired MockMvc mvc;
    @MockitoBean AcnePhotoService service;
    @MockitoBean com.skincarecopilot.chat.ConversationStore conversations;
    @Test void statusDoesNotRevealConfigurationSecrets() throws Exception {
        when(service.configured()).thenReturn(false);
        mvc.perform(get("/api/acne/status")).andExpect(status().isOk())
                .andExpect(jsonPath("$.configured").value(false)).andExpect(jsonPath("$.key").doesNotExist());
    }
    @Test void sendsFriendlyErrorForInvalidImage() throws Exception {
        when(service.analyze(anyString(),anyString(),any(),any())).thenThrow(new IllegalArgumentException("仅支持 JPEG 或 PNG 图片。"));
        mvc.perform(multipart("/api/acne/analyze").file(new MockMultipartFile("image","x.txt",MediaType.TEXT_PLAIN_VALUE,"not image".getBytes()))
                        .param("userId","demo-user").param("sessionId","session-1"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("仅支持 JPEG 或 PNG 图片。"));
    }
    @Test void retainsValidPhotoWhenModelFails() throws Exception {
        var output = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(2, 2, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", output);
        when(conversations.savePhoto(anyString(), anyString(), anyString(), any(), any())).thenReturn(7L);
        when(service.analyze(anyString(), anyString(), any(), any())).thenThrow(new IllegalStateException("视觉服务失败"));
        mvc.perform(multipart("/api/acne/analyze").file(new MockMultipartFile("image", "skin.png", MediaType.IMAGE_PNG_VALUE, output.toByteArray()))
                .param("userId", "demo-user").param("sessionId", "session-1"))
                .andExpect(status().isBadRequest());
        verify(conversations).savePhoto(eq("demo-user"), eq("session-1"), anyString(), any(), any());
        verify(conversations).updatePhotoResponse(eq("demo-user"), eq("session-1"), eq(7L), argThat(r -> r.answer().contains("图片已保存")));
    }
}
