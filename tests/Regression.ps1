$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot
$src=Join-Path $root 'HyperFCMLive/src/main'
$d=Split-Path (Get-ChildItem "$src/java" -Recurse -Filter Hooker.java).FullName
$c=Get-Content "$d/Hooker.java" -Raw
function Extract-Part($start,$end){
  $i=$c.IndexOf($start)
  $j=$c.IndexOf($end,$i+1)
  if($i -lt 0 -or $j -lt 0){throw "Missing $start"}
  $c.Substring($i,$j-$i)
}
if($c -match 'setSavedInstanceState|onHotReload' -or !(Select-String -Path "$src/resources/META-INF/xposed/module.prop" '^autoHotReload=false$')){throw 'hot reload'}
if($c -match 'isDeniedLocalNotification|NotificationManagerServiceImpl'){throw 'notification override'}
if($c -notmatch 'policy.allowsService\(intent.getAction\(\), resolveTargetPackage\(intent\)\)' -or $c -notmatch 'return FcmPolicy.withGms\(list\)'){throw 'policy wiring'}
$folder=Join-Path $env:TEMP "fcm-tests-$PID"
New-Item -ItemType Directory -Path $folder -Force | Out-Null
@"
package io.github.howard20181.hyperos.fcmlive.hyperos4;
import java.util.*;
class Regression {
    static class Log {static int INFO,WARN;}
    static String TAG="";
    static List<String> logs=new ArrayList<>();
    void log(int level,String tag,String msg,Throwable... err){logs.add(msg);}
    static class Looper {static Looper getMainLooper(){return new Looper();}}
    static Runnable retry;
    static long delay;
    static class Handler { Handler(Looper l){} boolean postDelayed(Runnable r,long t){retry=r;delay=t;return true;}}
    static class SharedPreferences {
        interface OnSharedPreferenceChangeListener {void changed(SharedPreferences p,String k);}
        OnSharedPreferenceChangeListener listener;
        void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l){listener=l;}
        void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l){listener=null;}
        int getInt(String k,int d){return 0;}
        boolean fail=true;
        boolean getBoolean(String k,boolean d){return true;}
        Set<String> getStringSet(String k,Set<String> d){if(fail)throw new IllegalStateException();return Set.of("x");}
    }
    SharedPreferences prefs=new SharedPreferences();
    SharedPreferences getRemotePreferences(String group){return prefs;}
    $(Extract-Part 'private volatile FcmPolicy' '// Weak reference')
    $(Extract-Part 'private final SharedPreferences.OnSharedPreferenceChangeListener' 'private void setHookId')
    $(Extract-Part 'private synchronized void initRemotePreferences' 'private static String resolveTargetPackage')
    static class Intent {static int FLAG_INCLUDE_STOPPED_PACKAGES=32;int flags;void addFlags(int n){flags|=n;}}
    static class Build {static class VERSION{static int SDK_INT=37;}static class VERSION_CODES{static int S=31;}}
    static class Context {}
    static class Stub {
        Object getThisObject(){return this;}
        Object get(Object self){return new Context();}
        void addToTemporaryAllowList(String p,int r,String tag,int ms){throw new SecurityException();}
    }
    Stub getPowerExemptionManager(Context c){return new Stub();}
    void broadcast(Intent intent){
        Stub mContextField=new Stub(),chain=new Stub();
        String targetPkg="x";
        $((Extract-Part '// The broadcast flag' '                        } catch (Throwable e) {').TrimEnd().TrimEnd('}').TrimEnd().TrimEnd('}'))
    }
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    void run(){
        String msg="com.google.firebase.MESSAGING_EVENT";
        for(int m:new int[]{0,1,2,9}){
            FcmPolicy p=new FcmPolicy(m,Set.of("x"),false);
            check(p.allowsService(msg,"x")== (m==0||m==1));
            check(p.allowsService(msg,"y")== (m==1));
            check(!p.allowsService("unrelated","x")&&!p.allowsService(null,"x")&&!p.allowsService(msg,null));
        }
        List<String> original=List.of("x","com.google.android.gms");
        var out=FcmPolicy.withGms(original);
        check(out.size()==3&&original.size()==2&&FcmPolicy.withGms(out).equals(out));
        Intent intent=new Intent();broadcast(intent);check(intent.flags==32);
        hit("disabled");check(logs.stream().noneMatch(s->s.contains("[HIT]")));
        initRemotePreferences();check(delay==2000&&remotePrefs==null&&prefs.listener==null);
        retry.run();check(delay==4000);
        prefs.fail=false;retry.run();check(isPackageAllowed("x")&&prefs.listener!=null);
        prefs.fail=true;prefs.listener.changed(prefs,"x");check(delay==2000&&isPackageAllowed("x")&&remotePrefs==null);
        prefs.fail=false;retry.run();check(remotePrefs==prefs);
        for(int i=0;i<5;i++)hit("sample");
        check(logs.stream().filter(s->s.contains("sample=")).count()==3);
        System.out.println("PASS 1-7: metadata, service scope, notification removal, exemption failure, retry/recovery, immutable list, sampled hits");
    }
    public static void main(String[] args){new Regression().run();}
}
"@ | Set-Content -Encoding utf8NoBOM "$folder/Regression.java"
javac -encoding UTF-8 -d $folder "$d/Utils.java" "$d/FcmPolicy.java" "$folder/Regression.java"
if($LASTEXITCODE){throw 'compile'}
java -cp $folder io.github.howard20181.hyperos.fcmlive.hyperos4.Regression
if($LASTEXITCODE){throw 'test'}


