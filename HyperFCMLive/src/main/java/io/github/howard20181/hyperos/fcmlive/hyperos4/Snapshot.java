package io.github.howard20181.hyperos.fcmlive.hyperos4;

import java.util.*;
import java.text.SimpleDateFormat;

/** Parses the deliberately narrow output of diagnose.sh. No message identifiers or bodies. */
final class Snapshot {
    static final String SYS="system_server", PK="com.miui.powerkeeper", GMS="com.google.android.gms";
    final Map<String,String> pid=new HashMap<>(), start=new HashMap<>(), config=new HashMap<>();
    final Map<String,List<String>> hooks=new HashMap<>();
    final Map<String,Integer> errors=new HashMap<>();
    final Map<String,String> hits=new LinkedHashMap<>();
    final Set<String> issues=new LinkedHashSet<>();
    String gcm, connection="未知", login="未知", freeze="暂无冻结统计", exits="", slowest="";
    boolean otherModuleSeen;
    long epoch, before, queue, after, maxBroadcast;
    int ok, stopped, timeout, samples, slow, queueSlow;
    boolean evidence, events;
    static String ms(long t){return t<1000?t+" ms":String.format(Locale.ROOT,"%.2f 秒",t/1000.0);}
    String date(){return new SimpleDateFormat("MM-dd HH:mm:ss",Locale.ROOT).format(new Date(epoch*1000));}
    static Snapshot parse(String raw,String version){
        Snapshot r=new Snapshot();
        if(!raw.trim().endsWith("\nEND") || !raw.startsWith("SNAP "))throw new IllegalArgumentException("快照不完整或进程变动");
        for(String row:raw.split("\n")){
            String[] a=row.trim().split(" +");
            if(a.length<2)continue;
            String v=a[1];
            switch(a[0]){
                case "SNAP" -> r.epoch=Long.parseLong(v);
                case "PID" -> r.pid.put(v,a[2]);
                case "GCM" -> r.gcm=v;
                case "LOGIN" -> r.login=v;
                case "CONNECTED" -> r.connection=v.equals("true")?"已连接":v.equals("false")?"未连接":"未知";
                case "START" -> r.start.put(v,a[2]);
                case "CONFIG" -> r.config.put(v,a[2]+" "+a[3]+" "+a[4]);
                case "HOOK" -> r.hooks.computeIfAbsent(v,k->new ArrayList<>()).add(a[2]);
                case "ERROR" -> r.errors.merge(v,1,Integer::sum);
                case "OTHER" -> {
                    if(a.length==3 && "legacy".equals(a[2]) && r.pid.containsValue(v))r.otherModuleSeen=true;
                }
                case "FREEZE" -> r.freeze="累计冻结 "+v.substring(7)+"  ·  存活 "+a[3].substring(5);
                case "EXIT" -> {
                    if(a[3].equals("reason=2")&&a[4].equals("status=9"))
                        r.exits+=v.substring(15)+" "+a[2].substring(0,8)+"  ·  SIGKILL（来源未知）\n";
                    else r.exits+=v.substring(15)+" "+a[2].substring(0,8)+"  ·  "+a[3]+"  "+a[4]+"\n";
                }
                case "EVENT" -> {
                    long time=Long.parseLong(a[3]);
                    if(v.equals("ok"))r.ok++;
                    if(v.equals("stopped"))r.stopped++;
                    if(v.equals("timeout"))r.timeout++;
                    if(!v.equals("ok")||time>=5000)r.issues.add(a[2]+" · "+(v.equals("stopped")?"停止状态":v.equals("timeout")?"无响应":"慢广播"));
                    if(time>=5000)r.slow++;
                    if(time>=r.maxBroadcast){r.maxBroadcast=time;r.slowest=a[2]+" · "+(a.length>4?a[4]:"未知");}
                    r.events=true;
                }
                case "DELAY" -> {
                    long q=Long.parseLong(a[3]);
                    r.before=Math.max(r.before,Long.parseLong(a[2]));
                    r.queue=Math.max(r.queue,q);
                    r.after=Math.max(r.after,Long.parseLong(a[4]));
                    r.samples++;if(q>=5000)r.queueSlow++;
                }
                case "HIT" -> {
                    if(!r.pid.containsValue(v)||!version.equals(r.start.get(v)))break;
                    String[] kv=a[2].split("=");
                    if(kv.length==2)r.hits.put(kv[0],kv[1]+"  ·  "+a[3]);
                }
            }
        }
        if(r.epoch<=0)throw new IllegalArgumentException();
        r.evidence=r.gcm!=null&&r.gcm.equals(r.pid.get(GMS));
        if(!r.evidence){r.connection="未知";r.login="未知";r.events=false;r.samples=0;r.issues.clear();}
        return r;
    }
    String scope(String name,String version){
        String id=pid.get(name);
        if(id==null)return "未找到当前进程";
        String tag=start.get(id);
        if(tag==null)return "PID "+id+" · 缺少本进程加载记录";
        if(!tag.equals(version))return "PID "+id+" · 日志版本 "+tag+"\n与已安装版本不一致，请核实重启时间";
        List<String> list=hooks.getOrDefault(id,Collections.emptyList());
        String[] required=name.equals(SYS)?new String[]{"GreezeManagerService#isAllowBroadcast","GreezeManagerService#checkImmobulusModeRestrict","ActivityManagerService#broadcastIntent","BroadcastQueueModernStubImpl#checkApplicationAutoStart","AutoStartManagerServiceStubImpl#isAllowStartService","GreezeManagerService#thawUid"}:
                new String[]{"AppStandbyController#updateRuleForUidLocked","AppStandbyController#setUidState","GmsObserver#onGoogleReachabilityChanged","GmsObserver#updateFrameworkGmsNetStatus"};
        int count=0;
        for(String key:required)if(list.stream().anyMatch(s->s.startsWith(key)))count++;
        int fail=errors.getOrDefault(id,0);
        return (count==required.length&&fail==0?"已挂载":"需核查")+"  ·  PID "+id+"  ·  "+tag.split("-")[0]
            +"\n关键项 "+count+"/"+required.length+"  ·  共 "+list.size()+" 条注册记录  ·  异常 "+fail;
    }
    String timing(){
        if(samples==0)return "暂无分段样本，不能判断排队情况";
        return samples+" 条明细，各阶段最大值（可能来自不同消息）\n到达前  "+ms(before)+"\n广播前排队  "+ms(queue)+"\n应用广播  "+ms(after)
            +"\n"+(queueSlow>0?queueSlow+" 条排队 ≥5 秒，建议复测普通优先级":"尚未观察到排队 ≥5 秒");
    }
    String delivery(){
        if(!events)return "暂无广播记录";
        return "成功 "+ok+"  ·  停止 "+stopped+"  ·  无响应 "+timeout
                +"\n耗时 ≥5 秒 "+slow+" 条  ·  最长 "+ms(maxBroadcast)+"\n"+slowest;
    }
    String stats(){
        String[][] fields={{"fcmBroadcast","广播放行"},{"temporaryAllow","临时豁免"},{"broadcastAutoStart","广播自启动"},{"greezeBroadcast","冻结检查放行"},{"thawEligible","解冻条件满足"},{"thawOk","广播解冻返回成功¹"},{"thawFalse","广播解冻返回否¹"},{"thawExpired","关联超时"},{"thawMismatch","目标或动作不符"},{"thawMissing","缺少关联"},{"allowError","豁免异常"},{"standbyRule","待机网络豁免"},{"processPolicy","进程名单"}};
        List<String> lines=new ArrayList<>();
        for(String[] f:fields)if(hits.containsKey(f[0]))lines.add(f[1]+"  ≥ "+hits.get(f[0]));
        return lines.isEmpty()?"暂无样本。打开主页命中统计并触发推送后再检测。":String.join("\n",lines)+"\n采样值为下限。¹ 含其他广播，不能单独证明某条 FCM 已送达。";
    }
}

