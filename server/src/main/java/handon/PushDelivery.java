package handon;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.*;
import java.security.*;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
class PushDelivery {
    private static final Logger log = LoggerFactory.getLogger(PushDelivery.class);
    private final Trial trial;
    private final Clock clock;
    private final ObjectMapper json;
    private final String team, kid, pem, topic, host;
    private final Map<String,String> devices = new ConcurrentHashMap<>();
    private final HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_2)
            .connectTimeout(Duration.ofSeconds(5)).build();
    private int cursor;
    private String bearer;
    private Instant refresh = Instant.MIN;

    PushDelivery(Trial trial, Clock clock, ObjectMapper json,
            @Value("${APNS_TEAM_ID:}") String team, @Value("${APNS_KEY_ID:}") String kid,
            @Value("${APNS_PRIVATE_KEY:}") String pem, @Value("${APNS_TOPIC:com.handon.poc}") String topic,
            @Value("${APNS_PRODUCTION:false}") boolean production) {
        this.trial=trial; this.clock=clock; this.json=json;
        this.team=team; this.kid=kid; this.pem=pem; this.topic=topic;
        this.host=production?"api.push.apple.com":"api.sandbox.push.apple.com";
    }
    void register(String actor,String token) {
        if(token==null || !token.matches("[a-fA-F0-9]{32,200}")) throw new Trial.Fault(400,"INVALID_INPUT");
        devices.entrySet().removeIf(e->e.getValue().equals(token));
        devices.put(actor,token);
    }
    void unregister(String actor){devices.remove(actor);}
    private static String b64(byte[] data){return Base64.getUrlEncoder().withoutPadding().encodeToString(data);}
    private String authorization() throws Exception {
        Instant now=clock.instant();
        if(now.isBefore(refresh)) return bearer;
        String header=b64(json.writeValueAsBytes(Map.of("alg","ES256","kid",kid)));
        String payload=b64(json.writeValueAsBytes(Map.of("iss",team,"iat",now.getEpochSecond())));
        String signing=header+"."+payload;
        String key=pem.replace("-----BEGIN PRIVATE KEY-----","").replace("-----END PRIVATE KEY-----","").replace("\\n","").replaceAll("\\s","");
        var secret=KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(key)));
        Signature sig=Signature.getInstance("SHA256withECDSAinP1363Format");
        sig.initSign(secret);
        sig.update(signing.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        bearer=signing+"."+b64(sig.sign());
        refresh=now.plus(Duration.ofMinutes(45));
        return bearer;
    }
    @Scheduled(fixedDelay=1000)
    void dispatch() {
        var events=trial.events();
        while(cursor<events.size()){
            var event=events.get(cursor++);
            String token=devices.get(event.recipient());
            if(token==null || team.isBlank() || kid.isBlank() || pem.isBlank()){
                log.info("push hand={} kind={} recipient={} provider=unconfigured",event.handId(),event.kind(),event.recipient());
                continue;
            }
            try {
                boolean offer=event.kind().equals("offer");
                var aps=Map.of("alert",offer?"상대가 손을 내밀었어요":"상대가 손을 잡았어요","category",offer?"HAND_OFFER":"HAND_HELD");
                var body=json.writeValueAsBytes(Map.of("aps",aps,"handId",event.handId()));
                var req=HttpRequest.newBuilder(URI.create("https://"+host+"/3/device/"+token))
                        .timeout(Duration.ofSeconds(10)).header("authorization","bearer "+authorization())
                        .header("apns-topic",topic).header("apns-push-type","alert")
                        .POST(HttpRequest.BodyPublishers.ofByteArray(body)).build();
                var reply=client.send(req,HttpResponse.BodyHandlers.ofString());
                log.info("push hand={} kind={} providerStatus={} apnsId={}",event.handId(),event.kind(),reply.statusCode(),reply.headers().firstValue("apns-id").orElse(""));
            } catch(Exception e){
                log.warn("push hand={} providerError={}",event.handId(),e.getClass().getSimpleName());
                if(e instanceof InterruptedException) Thread.currentThread().interrupt();
            }
        }
    }
}
