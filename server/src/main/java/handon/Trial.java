package handon;

import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;

/** Single-process, single-pair experiment. Provision test identities outside the app. */
@Service
public class Trial {
    public record View(String state, long revision, UUID handId, Instant deadline) {}
    public record Command(String action, long baseRevision, UUID handId) {}
    public record Event(String kind, String recipient, UUID handId, Instant receivedAt) {}
    public record Outcome(int status, String code, View view) {}
    record Key(String actor, UUID id) {}
    record Entry(Command command, Outcome outcome) {}

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(Trial.class);
    private final Clock clock;
    private final boolean mergeSimultaneous;
    private final Map<Key, Entry> receipts = new HashMap<>();
    private final Set<UUID> ended = new HashSet<>();
    private final Set<String> notifications = new HashSet<>();
    private final List<Event> events = new ArrayList<>();
    private UUID invitation;
    private Instant inviteExpiry;
    private String inviter, partner, sender;
    private long revision;
    private UUID hand;
    private Instant opened, deadline;
    private boolean held;

    Trial(Clock clock) { this(clock,true); }
    @org.springframework.beans.factory.annotation.Autowired
    Trial(Clock clock,@org.springframework.beans.factory.annotation.Value("${HANDON_MERGE_SIMULTANEOUS:true}") boolean mergeSimultaneous) {
        this.clock = clock;
        this.mergeSimultaneous = mergeSimultaneous;
    }
    public synchronized UUID invite(String actor) {
        if (partner != null || (inviter != null && !inviter.equals(actor) && validInvite()))
            throw new Fault(409,"CONNECTION_CONFLICT");
        inviter = actor;
        invitation = UUID.randomUUID();
        inviteExpiry = clock.instant().plus(Duration.ofHours(24));
        return invitation;
    }
    private boolean validInvite() { return inviteExpiry != null && clock.instant().isBefore(inviteExpiry); }
    public synchronized String preview(UUID token) {
        if (!token.equals(invitation) || !validInvite()) throw new Fault(410,"INVITE_EXPIRED");
        return inviter;
    }
    public synchronized void accept(String actor, UUID token) {
        if (token.equals(invitation) && actor.equals(partner)) return;
        preview(token);
        if (actor.equals(inviter) || partner != null) throw new Fault(409,"CONNECTION_CONFLICT");
        partner = actor;
    }
    public synchronized String peer(String actor) {
        if (partner == null) return null;
        if (actor.equals(partner)) return inviter;
        if (actor.equals(inviter)) return partner;
        return null;
    }
    public synchronized void preference(String actor, boolean enabled) {
        if (enabled) notifications.add(actor); else notifications.remove(actor);
    }
    public synchronized boolean preference(String actor) { return notifications.contains(actor); }
    synchronized List<Event> events() { return List.copyOf(events); }
    private void notifyPeer(String actor, String kind, Instant now) {
        String recipient = peer(actor);
        if (notifications.contains(recipient)) {
            events.add(new Event(kind, recipient, hand, now));
            log.info("logical recipient={} hand={} kind={} at={}",recipient,hand,kind,now);
        }
    }
    private void expire(Instant now) {
        if (hand != null && !now.isBefore(deadline)) {
            ended.add(hand);
            hand = null;
            deadline = null;
            held = false;
            revision++;
        }
    }
    private View snapshot(String actor) {
        String state = hand == null ? "IDLE" : held ? "HELD" : actor.equals(sender) ? "OFFERED" : "RECEIVED";
        return new View(state, revision, hand, deadline);
    }
    public synchronized View view(String actor) {
        if (peer(actor) == null) throw new Fault(403,"COUPLE_REQUIRED");
        expire(clock.instant());
        return snapshot(actor);
    }
    public synchronized Outcome submit(String actor, UUID id, Command cmd) {
        if (peer(actor) == null) throw new Fault(403,"COUPLE_REQUIRED");
        Key key = new Key(actor,id);
        Entry prior = receipts.get(key);
        if (prior != null) {
            if (!prior.command.equals(cmd)) throw new Fault(409,"KEY_REUSED");
            log.info("replay actor={} input={} originalStatus={} at={}",actor,id,prior.outcome.status(),clock.instant());
            return prior.outcome;
        }
        Instant now = clock.instant();
        expire(now);
        Outcome result;
        try {
            switch (cmd.action) {
                case "offer" -> offer(actor,cmd,now);
                case "grasp" -> grasp(actor,cmd,now);
                default -> throw new Fault(400,"INVALID_INPUT");
            }
            result = new Outcome(200,"OK",snapshot(actor));
        } catch (Fault e) { result = new Outcome(e.status,e.getMessage(),null); }
        receipts.put(key,new Entry(cmd,result));
        log.info("input actor={} input={} action={} seen={} target={} received={} status={} hand={} revision={} deadline={}",
                actor,id,cmd.action,cmd.baseRevision,cmd.handId,now,result.status(),hand,revision,deadline);
        return result;
    }
    private void offer(String actor, Command cmd, Instant now) {
        if (cmd.handId != null) throw new Fault(400,"INVALID_INPUT");
        if (hand != null && !held && actor.equals(sender)) return;
        if (mergeSimultaneous && hand != null && !held && cmd.baseRevision == revision - 1
                && !now.isAfter(opened.plusSeconds(2))) {
            hold(actor,now);
            return;
        }
        if (hand != null || cmd.baseRevision != revision) throw new Fault(409,"STATE_CHANGED");
        sender = actor;
        hand = UUID.randomUUID();
        opened = now;
        deadline = now.plus(Duration.ofHours(24));
        revision++;
        notifyPeer(actor,"offer",now);
    }
    private void grasp(String actor, Command cmd, Instant now) {
        if (cmd.handId == null) throw new Fault(400,"INVALID_INPUT");
        if (ended.contains(cmd.handId)) throw new Fault(410,"HAND_ENDED");
        if (!cmd.handId.equals(hand)) throw new Fault(404,"NOT_FOUND");
        if (actor.equals(sender)) throw new Fault(403,"FORBIDDEN");
        if (held) return;
        if (cmd.baseRevision != revision) throw new Fault(409,"STATE_CHANGED");
        hold(actor,now);
    }
    private void hold(String actor, Instant now) {
        held = true;
        deadline = now.plus(Duration.ofHours(6));
        revision++;
        notifyPeer(actor,"grasp",now);
    }
    static class Fault extends RuntimeException {
        final int status;
        Fault(int status, String name) { super(name); this.status = status; }
    }
}
