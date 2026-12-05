package com.erp.erp_cloud.posting;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * C3: the door Cloud Scheduler knocks on every minute to run the relay.
 * Outside /api (no user, no company): JwtAuthenticationFilter and
 * TenantFilter skip /internal/, and SecurityConfig lets it through. It is
 * protected by a shared secret instead (header X-Relay-Token, value of
 * app.posting.relay.token / POSTING_RELAY_TOKEN). Without a configured
 * token it answers 404, as if it did not exist.
 */
@RestController
@RequestMapping("/internal/posting-relay")
public class PostingRelayController {

    static final int BATCH_SIZE = 50;

    private final PostingRelayService relay;
    private final byte[] token;

    public PostingRelayController(PostingRelayService relay,
                                  @Value("${app.posting.relay.token:}") String token) {
        this.relay = relay;
        this.token = token == null ? new byte[0] : token.trim().getBytes(StandardCharsets.UTF_8);
    }

    @PostMapping("/run")
    public ResponseEntity<PostingRelayService.RelayResult> run(
            @RequestHeader(value = "X-Relay-Token", required = false) String given) {
        if (token.length == 0) {
            return ResponseEntity.notFound().build();
        }
        byte[] givenBytes = given == null ? new byte[0] : given.trim().getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(token, givenBytes)) {
            return ResponseEntity.status(403).build();
        }
        return ResponseEntity.ok(relay.runOnce(BATCH_SIZE));
    }
}
