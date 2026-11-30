package handon;

import java.util.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@CrossOrigin(origins={"capacitor://localhost","http://localhost:5173"},allowedHeaders={"Authorization","Content-Type","Idempotency-Key"})
class Api {
    private final Trial trial;
    private final Map<String,String> credentials;
    private final PushDelivery push;
    Api(Trial trial, PushDelivery push, @Value("${HANDON_TOKEN_A:}") String a, @Value("${HANDON_TOKEN_B:}") String b) {
        this.trial = trial;
        this.push = push;
        credentials = Map.of("A",a,"B",b);
        if (!a.isBlank() && a.equals(b)) throw new IllegalArgumentException("Use distinct trial credentials");
    }
    private String actor(String header) {
        for (var entry : credentials.entrySet()) {
            if (!entry.getValue().isBlank() && MessageDigest.isEqual(header.getBytes(StandardCharsets.UTF_8),
                    ("Bearer " + entry.getValue()).getBytes(StandardCharsets.UTF_8))) return entry.getKey();
        }
        throw new Trial.Fault(401,"UNAUTHORIZED");
    }
    @GetMapping("/health") Map<String,String> health() { return Map.of("status","up"); }
    @GetMapping("/api/me") Map<String,Object> me(@RequestHeader(defaultValue="") String authorization) {
        String who = actor(authorization);
        return Map.of("actor",who,"peer",Objects.toString(trial.peer(who),""),"notifications",trial.preference(who));
    }
    @PostMapping("/api/invites") Map<String,UUID> invite(@RequestHeader(defaultValue="") String authorization) {
        return Map.of("invite",trial.invite(actor(authorization)));
    }
    @GetMapping("/api/invites/{id}") Map<String,String> preview(@RequestHeader(defaultValue="") String authorization,@PathVariable UUID id) {
        actor(authorization);
        return Map.of("inviter",trial.preview(id));
    }
    @PostMapping("/api/invites/{id}/accept") void accept(@RequestHeader(defaultValue="") String authorization,@PathVariable UUID id) {
        trial.accept(actor(authorization),id);
    }
    @PutMapping("/api/preferences") void prefs(@RequestHeader(defaultValue="") String authorization,@RequestParam boolean enabled) {
        trial.preference(actor(authorization),enabled);
    }
    record Device(String token) {}
    @PutMapping("/api/device") void register(@RequestHeader(defaultValue="") String authorization,@RequestBody Device device) {
        push.register(actor(authorization),device.token);
    }
    @DeleteMapping("/api/device") void unregister(@RequestHeader(defaultValue="") String authorization) {
        push.unregister(actor(authorization));
    }
    @GetMapping("/api/hand") Trial.View hand(@RequestHeader(defaultValue="") String authorization) {
        return trial.view(actor(authorization));
    }
    record Input(Long baseRevision, UUID handId) {}
    @PostMapping("/api/hand/{action}") ResponseEntity<?> command(@RequestHeader(defaultValue="") String authorization,
            @RequestHeader("Idempotency-Key") UUID id,@PathVariable String action,@RequestBody Input input) {
        if (input.baseRevision == null || input.baseRevision < 0) throw new Trial.Fault(400,"INVALID_INPUT");
        var outcome = trial.submit(actor(authorization),id,new Trial.Command(action,input.baseRevision,input.handId));
        if (outcome.status()!=200) throw new Trial.Fault(outcome.status(),outcome.code());
        return ResponseEntity.ok(outcome.view());
    }
    @ExceptionHandler(Trial.Fault.class) ResponseEntity<?> fault(Trial.Fault e) {
        return ResponseEntity.status(e.status).body(Map.of("errorName",e.getMessage(),"errorCode",String.valueOf(e.status)));
    }
}
