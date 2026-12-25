package com.skincarecopilot.context;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import com.skincarecopilot.profile.ProfileService;

/** Server-created scope. Model arguments never select owner, role or task revision. */
public record ContextScope(String owner,String session,String contextId,String role,String revision) {
    public ContextScope {
        ProfileService.validateUserId(owner);
        if(session==null||!session.matches("[A-Za-z0-9_-]{1,64}")||contextId==null||!contextId.matches("[A-Za-z0-9_:.-]{1,128}")
                ||role==null||!role.matches("[A-Za-z0-9_-]{1,64}")||revision==null||revision.length()>128)
            throw new IllegalArgumentException("Invalid context scope");
    }
    public String key(){return digest(owner+"\u0000"+session+"\u0000"+contextId+"\u0000"+role);}
    public boolean sameTask(ContextScope other){return owner.equals(other.owner)&&session.equals(other.session)&&contextId.equals(other.contextId);}
    public static String digest(String value){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
}
