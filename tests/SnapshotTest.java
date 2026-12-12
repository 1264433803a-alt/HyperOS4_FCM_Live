package io.github.howard20181.hyperos.fcmlive.hyperos4;
import java.nio.file.*;
public class SnapshotTest {
    static final String VER="1.6.4-hyperos4";
    static void check(boolean yes,String test){if(!yes)throw new AssertionError(test);}
    public static void main(String[] args)throws Exception{
        String a="SNAP 1797083678\nPID system_server 12 1000\nPID com.google.android.gms 20 10125\nGCM 20\nCONNECTED true\nSTART 12 "+VER+"\n";
        String events="EVENT ok com.whatsapp 20109 NORMAL\nEVENT ok com.whatsapp 20098 HIGH\nEVENT timeout a.b 2 HIGH\nEVENT stopped a.c 4 HIGH\nDELAY 1799778 1799774 0 4\n";
        String hits="HIT 12 thawEligible=2 20:00:00\nHIT 17 thawFalse=1 20:00:00\n";
        Snapshot sample=Snapshot.parse(a+events+hits+"END",VER);
        check(!Snapshot.parse(a+"OTHER 12 obsolete\nEND",VER).otherModuleSeen,"ignore obsolete integration");
        check(Snapshot.parse(a+"OTHER 12 legacy\nEND",VER).otherModuleSeen,"independent overlap warning");
        check(!Snapshot.parse(a+"OTHER 13 legacy\nEND",VER).otherModuleSeen,"stale PID");
        check(sample.ok==2&&sample.stopped==1&&sample.timeout==1&&sample.slow==2&&sample.maxBroadcast==20109,"broadcast");
        check(sample.queue==0&&sample.before==1799774&&sample.after==4,"delay");
        check(sample.hits.size()==1&&sample.stats().contains("≥ 2"),"pid filter");
        check(sample.scope(Snapshot.SYS,VER).contains("需核查"),"partial");
        check(Snapshot.parse(a+hits+"END","old").hits.isEmpty(),"build mismatch");
        check(!Snapshot.parse(a.replace("GCM 20","GCM 21")+events+"END",VER).events,"wrong user");
        check(Snapshot.parse("SNAP 123\nEND",VER).connection.equals("未知"),"unknown");
        try{Snapshot.parse(a+"CHANGED",VER);throw new AssertionError("changed");}catch(IllegalArgumentException expected){}
        for(String path:args){
            var r=Snapshot.parse(Files.readString(Path.of(path)).replace("\r",""),VER);
            System.out.println(r.date()+" "+r.connection+" "+r.freeze+" "+r.exits);
            System.out.println(r.scope(Snapshot.SYS,VER)+"\n"+r.scope(Snapshot.PK,VER)+"\n"+r.timing()+"\n"+r.delivery());
            System.out.println(r.stats());
        }
        System.out.println("PASS diagnostics");
    }
}
