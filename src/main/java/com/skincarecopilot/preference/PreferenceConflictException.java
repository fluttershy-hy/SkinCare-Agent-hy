package com.skincarecopilot.preference;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public class PreferenceConflictException extends ResponseStatusException {
    public PreferenceConflictException(){super(HttpStatus.CONFLICT,"偏好、提案或版本已变化，请刷新后重新确认；本次旧结果未保存。");}
}
