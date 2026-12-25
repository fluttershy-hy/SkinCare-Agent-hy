package com.skincarecopilot.context;
import com.skincarecopilot.auth.Identity;
import java.util.List;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
@RestController
@RequestMapping("/api/context/evidence")
public class EvidenceController {
    private final EvidenceStore store;private final Identity identity;
    public EvidenceController(EvidenceStore store,Identity identity){this.store=store;this.identity=identity;}
    @GetMapping("/{id}") public ResponseEntity<EvidenceStore.Page> read(@PathVariable String id,
            @RequestParam(defaultValue="0") int offset,@RequestParam(defaultValue="2048") int bytes,
            @RequestParam(defaultValue="") List<String> fields){
        var page=store.readForOwner(id,identity.current(),offset,bytes,fields);
        return ResponseEntity.status(switch(page.status()){
            case NOT_FOUND->HttpStatus.NOT_FOUND;case EXPIRED->HttpStatus.GONE;case STALE->HttpStatus.CONFLICT;default->HttpStatus.OK;
        }).body(page);
    }
    @ExceptionHandler(IllegalArgumentException.class) ResponseEntity<String> invalid(){return ResponseEntity.badRequest().body("证据读取参数不合法");}
}
