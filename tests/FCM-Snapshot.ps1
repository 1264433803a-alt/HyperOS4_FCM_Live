param([Parameter(Mandatory=$true)][string]$Serial,[string]$Adb="adb.exe")
$ErrorActionPreference="Stop"
$pkg="io.github.howard20181.hyperos.fcmlive.hyperos4"
if(!(Test-Path -LiteralPath $Adb)){$Adb=(Get-Command adb.exe).Source}
$script=@'
#!/system/bin/sh
# One-shot, read-only. Only pass metadata to the diagnostic panel.
export LC_ALL=C
[ "$(id -u)" = 0 ] || exit 13
echo "SNAP $(date +%s)"
pids() {
  ps -A -o UID,PID,NAME | awk '($1==1000 && ($3=="system_server" || $3=="com.miui.powerkeeper")) || ($1>=10000 && $1<100000 && $3=="com.google.android.gms"){print "PID",$3,$2,$1}'
}
before="$(pids)"
echo "$before"
uid=$(pm list packages -U --user 0 com.google.android.gms | awk '$1=="package:com.google.android.gms"{sub("uid:","",$2); print $2;exit}')
dumpsys -t 4 activity service com.google.android.gms/.gcm.GcmService 2>/dev/null | awk '
/^SERVICE / {ok=($0~/user=0([ ]|$)/);if(ok){sub("pid:?", "", $4);sub("=","",$4);print "GCM",$4}}
!ok{next}
/Is client connected:/ {print "CONNECTED",$NF}
/failedLogins=/ {split($0,a,"failedLogins=");split(a[2],b,",");print "LOGIN",b[1]}
/Successful broadcast to |Failed to broadcast to stopped app |No response to broadcast from / {
  kind="ok"; if(/stopped app/)kind="stopped";else if(/No response/)kind="timeout";
  split($0,a,"time=");split(a[2],b,"ms");split($0,c,"priority=");split(c[2],d,")");
  sub(/^.*(Successful broadcast to |Failed to broadcast to stopped app |No response to broadcast from )/,"");
  print "EVENT",kind,$1,b[1]+0,d[1]
}
/Total Delay: .*Server-to-Client: .*Pre-Broadcast Queue: .*App Broadcast:/{
  gsub(/[^0-9]+/," ");print "DELAY",$1,$2,$3,$4
}'
if [ -n "$uid" ]; then
  dumpsys -t 3 greezer 2>/dev/null | awk -v u="$uid" '$1=="[com.google.android.gms]"&&$2=="uid="u{getline;if($1~/^frozen=/)print "FREEZE",$1,$2,$3;exit}'
fi
dumpsys -t 3 activity exit-info com.google.android.gms 2>/dev/null | awk '
/timestamp=/{main=($0~/user=0([ ]|$)/);stamp=$1" "$2}
main && $1=="process=com.google.android.gms" {print "EXIT",stamp,$2,$NF;if(++n>=3)exit}'
f=$(ls -t /data/adb/lspd/log/modules_*.log 2>/dev/null | head -1)
if [ -n "$f" ] && [ -r "$f" ];then
  grep -F -e '[io.github.howard20181.hyperos.fcmlive.hyperos4,HyperGreeze4,' -e '[com.xakumx.os4.fcmfix,' -e '[io.github.howard20181.hyperos.fcmlive,' "$f" | awk '
  /LSPosedFramework/ {
    pid=$4+0; if(pid<=0)next
    if(!index($0,"[io.github.howard20181.hyperos.fcmlive.hyperos4,HyperGreeze4,")){if(!seen2[pid]++) print "OTHER",pid,"legacy";next}
    time=substr($2,12,8)
    if(/onSystemServerStarting v|onPackageReady v/){sub(/^.*(onSystemServerStarting|onPackageReady) v/,"");print "START",pid,$1}
    else if(/\[OK\] Hooked /){sub(/^.*Hooked /,"");print "HOOK",pid,$1}
    else if(/\[HIT\] /){print "HIT",pid,$NF,time}
    else if(/\[FAIL\]|Failed in |Temporary allowlist unavailable/){print "ERROR",pid,time}
    else if(/\[CONFIG\] mode=/){print "CONFIG",pid,$(NF-2),$(NF-1),$NF}
  }'
fi
[ "$before" = "$(pids)" ] && echo END || echo CHANGED

'@
$path="/sdcard/Android/data/$pkg/files"
if(!((& $Adb -s $Serial shell pm path $pkg) -match '^package:')){throw "Module not installed or device offline"}
$data=$script.Replace("`r","") | & $Adb -s $Serial shell "su -c sh"
if($LASTEXITCODE -ne 0 -or $data[0] -notmatch '^SNAP [0-9]+$' -or $data[-1] -ne "END"){throw "No valid snapshot. Check USB, root and process state, then retry."}
$file=Join-Path $PSScriptRoot ("snapshot-"+[guid]::NewGuid().ToString("N")+".tmp")
try{
    [IO.File]::WriteAllText($file,($data -join "`n"),[Text.UTF8Encoding]::new($false))
    & $Adb -s $Serial shell "mkdir -p $path"
    if($LASTEXITCODE){throw "Open the app once and retry."}
    & $Adb -s $Serial push $file "$path/fcm-snapshot.txt"
    if($LASTEXITCODE){throw "Snapshot transfer failed"}
    Write-Output "Snapshot ready. Open Diagnostics and select the ADB snapshot button."
}finally{if(Test-Path -LiteralPath $file){Remove-Item -LiteralPath $file}}

