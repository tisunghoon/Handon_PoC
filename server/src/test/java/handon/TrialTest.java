package handon;

import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import static org.junit.jupiter.api.Assertions.*;

class TrialTest {
    static final class TestClock extends Clock {
        Instant now = Instant.parse("2026-11-23T09:00:00Z");
        public Instant instant(){return now;}
        public ZoneId getZone(){return ZoneOffset.UTC;}
        public Clock withZone(ZoneId zone){return this;}
        void advance(Duration delta){now=now.plus(delta);}
    }
    final TestClock time = new TestClock();
    final Trial t = new Trial(time);
    final Trial.Command offer = new Trial.Command("offer",0,null);
    UUID invite;
    @BeforeEach void pair() {
        invite=t.invite("A");
        assertThrows(Trial.Fault.class,()->t.view("A"));
        assertEquals("A",t.preview(invite));
        t.accept("B",invite);
        t.preference("A",true);
        t.preference("B",true);
    }
    Trial.Outcome send(String actor,Trial.Command cmd){return t.submit(actor,UUID.randomUUID(),cmd);}
    Trial.Command grasp(Trial.View v){return new Trial.Command("grasp",v.revision(),v.handId());}

    @Test void inviteReplayAndIsolation(){
        t.accept("B",invite);
        assertEquals("B",t.peer("A"));
        assertThrows(Trial.Fault.class,()->t.accept("C",invite));
        assertThrows(Trial.Fault.class,()->t.view("C"));
        assertThrows(Trial.Fault.class,()->t.submit("C",UUID.randomUUID(),offer));
    }
    @ParameterizedTest @CsvSource({"1999,A,true","2000,A,true","2001,A,false","1999,B,true","2000,B,true","2001,B,false"})
    void simultaneousOffers(int millis,String first,boolean merge){
        var initial=send(first,offer).view();
        time.advance(Duration.ofMillis(millis));
        String second=t.peer(first);
        var result=send(second,offer);
        assertEquals(merge?200:409,result.status());
        assertEquals(merge?"HELD":"RECEIVED",t.view(second).state());
        assertEquals(initial.handId(),t.view(second).handId());
        assertEquals(merge?2:1,t.events().size());
        if(!merge) assertEquals("HELD",send(second,grasp(t.view(second))).view().state());
    }
    @ParameterizedTest @CsvSource({"true,true,2","false,true,1","true,false,1","false,false,0"})
    void preferencesRepeatAndRead(boolean a,boolean b,int count){
        t.preference("A",a); t.preference("B",b);
        var one=send("A",offer).view();
        assertEquals(one,send("A",offer).view());
        var target=t.view("B");
        assertEquals("RECEIVED",target.state());
        assertEquals(403,send("A",grasp(one)).status());
        var held=send("B",grasp(target)).view();
        assertEquals(held,send("B",grasp(target)).view());
        assertEquals(held,t.view("A"));
        assertEquals(count,t.events().size());
        assertEquals(b?1:0,t.events().stream().filter(e->e.recipient().equals("B") && e.kind().equals("offer")).count());
        assertEquals(a?1:0,t.events().stream().filter(e->e.recipient().equals("A") && e.kind().equals("grasp")).count());
    }
    @ParameterizedTest @CsvSource({"1,true","3,false"})
    void lateFirstArrival(int apartSeconds,boolean merges){
        // Both tapped at 09:00 with revision zero; neither request reached the server.
        time.advance(Duration.ofHours(4));
        assertEquals(0,t.events().size());
        var first=send("A",offer);
        time.advance(Duration.ofSeconds(apartSeconds));
        var second=send("B",offer);
        assertEquals(merges?200:409,second.status());
        assertEquals(merges?"HELD":"RECEIVED",t.view("B").state());
        assertEquals(first.view().handId(),t.view("B").handId());
        assertEquals(merges?2:1,t.events().size());
    }
    @ParameterizedTest @CsvSource({"1","3"})
    void explicitChoiceWithSameDelayedInputs(int separation){
        Trial explicit = new Trial(time,false);
        explicit.accept("B",explicit.invite("A"));
        explicit.preference("A",true);
        explicit.preference("B",true);
        time.advance(Duration.ofHours(4));
        explicit.submit("A",UUID.randomUUID(),offer);
        time.advance(Duration.ofSeconds(separation));
        assertEquals(409,explicit.submit("B",UUID.randomUUID(),offer).status());
        assertEquals("RECEIVED",explicit.view("B").state());
        assertEquals(1,explicit.events().size());
        var confirmation = explicit.submit("B",UUID.randomUUID(),grasp(explicit.view("B")));
        assertEquals("HELD",confirmation.view().state());
        assertEquals(2,explicit.events().size());
    }
    @Test void oneLateFirstArrival(){
        send("A",offer);
        time.advance(Duration.ofHours(4));
        assertEquals(409,send("B",offer).status());
        assertEquals("RECEIVED",t.view("B").state());
        assertEquals(1,t.events().size());
    }
    @Test void exactEndAndOldRetry(){
        UUID key=UUID.randomUUID();
        var original=t.submit("A",key,offer);
        var received=t.view("B");
        time.advance(Duration.ofHours(24));
        assertEquals("IDLE",t.view("B").state());
        assertEquals(410,send("B",grasp(received)).status());
        var next=send("A",new Trial.Command("offer",t.view("A").revision(),null)).view();
        assertEquals(original,t.submit("A",key,offer));
        assertEquals(next,t.view("A"));
        assertEquals(410,send("B",grasp(received)).status());
        assertEquals(2,t.events().size());
    }
    @Test void responseLostAndFirstArrivalBlocked(){
        var initial=send("A",offer).view();
        time.advance(Duration.ofHours(24).minusMinutes(1));
        assertEquals("RECEIVED",t.view("B").state());
        UUID key=UUID.randomUUID();
        var cmd=grasp(initial);
        var result=t.submit("B",key,cmd);
        time.advance(Duration.ofMinutes(2));
        assertEquals(result,t.submit("B",key,cmd));
        time.now=result.view().deadline().minusMillis(1);
        assertEquals("HELD",t.view("A").state());
        time.advance(Duration.ofMillis(1));
        assertEquals("IDLE",t.view("B").state());
        assertEquals(result,t.submit("B",key,cmd));
        assertThrows(Trial.Fault.class,()->t.submit("B",key,offer));
        assertEquals(2,t.events().size());
    }
}
