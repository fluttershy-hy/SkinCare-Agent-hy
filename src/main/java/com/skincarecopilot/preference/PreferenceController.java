package com.skincarecopilot.preference;

import com.skincarecopilot.auth.Identity;
import java.util.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/preferences")
public class PreferenceController {
    private final PreferenceStore store;private final Identity identity;
    public PreferenceController(PreferenceStore store,Identity identity){this.store=store;this.identity=identity;}
    public record ProposalRequest(String kind,String value,String targetId,Long expectedTargetVersion,Long sourceTurnId){}
    public record Confirmation(long expectedVersion,boolean confirmed){}
    @GetMapping public PreferenceSnapshot list(){return store.snapshot(identity.current());}
    @GetMapping("/proposals") public List<PreferenceStore.Proposal> proposals(){return store.proposals(identity.current());}
    @PostMapping("/proposals") public PreferenceStore.Proposal propose(@RequestBody ProposalRequest request){
        return store.propose(identity.current(),request.kind(),request.value(),request.targetId(),request.expectedTargetVersion(),request.sourceTurnId());
    }
    @PostMapping("/proposals/{id}/confirm") public PreferenceSnapshot.Fact confirm(@PathVariable String id,@RequestBody Confirmation confirmation){
        if(!confirmation.confirmed())throw new IllegalArgumentException("请明确确认所展示的提案");
        return store.confirm(identity.current(),id,confirmation.expectedVersion());
    }
    @DeleteMapping("/{id}") public Map<String,Boolean> delete(@PathVariable String id,@RequestParam long expectedVersion){store.delete(identity.current(),id,expectedVersion);return Map.of("deleted",true);}
    @DeleteMapping("/proposals/{id}") public Map<String,Boolean> cancel(@PathVariable String id,@RequestParam long expectedVersion){store.cancel(identity.current(),id,expectedVersion);return Map.of("cancelled",true);}
    @ExceptionHandler(IllegalArgumentException.class) ResponseEntity<Map<String,String>> invalid(IllegalArgumentException e){return ResponseEntity.badRequest().body(Map.of("error",e.getMessage()));}
    @ExceptionHandler(PreferenceConflictException.class) ResponseEntity<Map<String,String>> conflict(PreferenceConflictException e){return ResponseEntity.status(409).body(Map.of("error",e.getReason()));}
}
