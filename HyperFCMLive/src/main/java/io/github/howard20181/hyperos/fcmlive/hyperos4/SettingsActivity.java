package io.github.howard20181.hyperos.fcmlive.hyperos4;

import android.graphics.*;
import android.graphics.drawable.*;
import android.content.res.Configuration;
import android.text.TextUtils;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.ImageView;

import java.util.concurrent.Executors;

import android.app.Activity;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

public class SettingsActivity extends Activity {
    private static final int ID_MODE_WHITELIST = 1001;
    private static final int ID_MODE_GLOBAL = 1002;
    private static final int ID_MODE_GMS_ONLY = 1003;

    private TextView statusText;
    private TextView countText;
    private RadioGroup modeGroup;
    private RadioButton rbWhitelist;
    private RadioButton rbGlobal;
    private RadioButton rbGmsOnly;
    private EditText searchInput;
    private CheckBox showSystemCheck;
    private Button importPresetBtn;
    private ListView listView;

    private SharedPreferences remotePrefs;
    private final Set<String> selectedPackages = new HashSet<>(Utils.DEFAULT_ALLOW_LIST);
    private final List<AppEntry> allApps = new ArrayList<>();
    private final List<AppEntry> filteredApps = new ArrayList<>();
    private AppListAdapter adapter;
    private boolean updatingUi = false;

    private static final class AppEntry {
        final String packageName;
        final String label;
        final boolean isSystem;

        AppEntry(String packageName, String label, boolean isSystem) {
            this.packageName = packageName;
            this.label = label;
            this.isSystem = isSystem;
        }
    }

    private boolean dark;
    private int bg, surface, ink, sub, blue, tint, line, field;
    private TextView caption, emptyState;
    private CheckBox diagnostics;
    private String framework;
    private boolean disconnected;
    private final android.util.LruCache<String, Drawable> icons = new android.util.LruCache<>(24);
    private final java.util.concurrent.ExecutorService loader = Executors.newSingleThreadExecutor();

    private int color(int light, int night) { return dark ? night : light; }
    private GradientDrawable shape(int fill, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radius));
        return g;
    }
    private Drawable ripple(int base, int radius) {
        return new RippleDrawable(android.content.res.ColorStateList.valueOf(0x214478ff),
                shape(base,radius),shape(Color.WHITE,radius));
    }
    private LinearLayout box(boolean vertical) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(vertical ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }
    private LinearLayout.LayoutParams grow() {return new LinearLayout.LayoutParams(0,-2,1);}
    private TextView label(String value, int size, int color, boolean medium) {
        TextView v=new TextView(this);
        v.setText(value);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setIncludeFontPadding(false);
        if(medium) v.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        return v;
    }
    private void single(TextView v) {
        v.setSingleLine();
        v.setEllipsize(TextUtils.TruncateAt.END);
    }
    private Drawable glyph(String kind, int size, int color) {
        return new Drawable() {
            final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override public int getIntrinsicHeight(){return dp(size);}
            @Override public int getIntrinsicWidth(){return dp(size);}
            @Override public void setAlpha(int a){p.setAlpha(a);}
            @Override public void setColorFilter(ColorFilter f){p.setColorFilter(f);}
            @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
            @Override public void draw(Canvas c){
                c.save();
                Rect b=getBounds();
                c.translate(b.left,b.top);
                c.scale(b.width()/24f,b.height()/24f);
                p.setColor(color);
                p.setStrokeWidth(1.85f);
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setStrokeJoin(Paint.Join.ROUND);
                p.setStyle(Paint.Style.STROKE);
                Path path=new Path();
                switch(kind) {
                    case "theme" -> {
                        c.drawCircle(12,12,8.7f,p);
                        p.setStyle(Paint.Style.FILL);
                        c.drawArc(5,5,19,19,90,180,true,p);
                    }
                    case "search" -> { c.drawCircle(10.5f,10.5f,7,p); c.drawLine(16,16,21,21,p); }
                    case "list" -> {
                        for(int y:new int[]{6,12,18}){
                            c.drawLine(3,y,4.8f,y+1.8f,p); c.drawLine(4.8f,y+1.8f,8,y-1.7f,p);
                            c.drawLine(11.5f,y,21,y,p);
                        }
                    }
                    case "globe" -> {
                        c.drawCircle(12,12,9,p); c.drawOval(8,3,16,21,p); c.drawLine(3,12,21,12,p);
                    }
                    case "shield" -> {
                        path.moveTo(12,2.5f); path.lineTo(20,5.7f); path.lineTo(20,11);
                        path.quadTo(20,18,12,21.5f); path.quadTo(4,18,4,11);
                        path.lineTo(4,5.7f); path.close(); c.drawPath(path,p);
                        c.drawLine(8.5f,12,11,14.5f,p); c.drawLine(11,14.5f,16,9.5f,p);
                    }
                    case "dot" -> {p.setStyle(Paint.Style.FILL);c.drawCircle(12,12,9,p);}
                    case "off" -> {p.setStrokeWidth(1.5f);c.drawCircle(12,12,10,p);}
                    case "on" -> {
                        p.setStyle(Paint.Style.FILL);c.drawCircle(12,12,11,p);
                        p.setColor(Color.WHITE);p.setStrokeWidth(2.1f);
                        c.drawLine(6.9f,12,10.4f,15.5f,p); c.drawLine(10.4f,15.5f,17.3f,8.7f,p);
                    }
                }
                c.restore();
            }
        };
    }
    private Drawable toggle(boolean enabled){
        GradientDrawable track=shape(enabled?0xff3478ff:color(0xffb8bdc8,0xff51535c),14);
        track.setSize(dp(44),dp(26));
        GradientDrawable knob=shape(Color.WHITE,10);
        LayerDrawable layers=new LayerDrawable(new Drawable[]{track,knob});
        layers.setLayerInset(1,dp(enabled?21:3),dp(3),dp(enabled?3:21),dp(3));
        return layers;
    }
    private StateListDrawable states(Drawable on, Drawable off){
        StateListDrawable s=new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_checked},on);
        s.addState(new int[]{},off);
        return s;
    }
    private android.content.res.ColorStateList colors(int on,int off) {
        return new android.content.res.ColorStateList(new int[][]{{android.R.attr.state_checked},{}},new int[]{on,off});
    }
    private RadioButton mode(int id,String text,String icon){
        RadioButton v=new RadioButton(this);
        v.setId(id);
        v.setButtonDrawable(null);
        v.setGravity(Gravity.CENTER);
        v.setText(text);
        v.setIncludeFontPadding(false);
        v.setTextSize(14);
        v.setTypeface(Typeface.create("sans-serif-medium",0));
        v.setTextColor(colors(blue,ink));
        v.setCompoundDrawablesWithIntrinsicBounds(null,states(glyph(icon,24,blue),glyph(icon,24,sub)),null,null);
        v.setCompoundDrawablePadding(dp(7));
        v.setPadding(dp(2),dp(12),dp(2),dp(12));
        v.setBackground(states(ripple(tint,16),ripple(field,16)));
        v.setEnabled(false);
        RadioGroup.LayoutParams lp=new RadioGroup.LayoutParams(0,-1,1);
        lp.setMargins(dp(3),0,dp(3),0);
        modeGroup.addView(v,lp);
        return v;
    }
    private void describeMode(){
        caption.setText(switch(modeGroup.getCheckedRadioButtonId()){
            case ID_MODE_GLOBAL -> "允许所有 FCM 应用被推送唤醒";
            case ID_MODE_GMS_ONLY -> "仅保持 GMS 连接，不唤醒第三方应用";
            default -> "仅唤醒白名单内的应用，推荐使用";
        });
    }
    private void status(){
        boolean ok=remotePrefs!=null;
        statusText.setText(ok ? framework : disconnected ? "连接已断开，请在 LSPosed 中启用模块" : "正在连接 LSPosed…");
        statusText.setCompoundDrawablesWithIntrinsicBounds(glyph("dot",10,ok?color(0xff12ad78,0xff42d5a2):0xffe79835),null,null,null);
        statusText.setCompoundDrawablePadding(dp(5));
    }
    private int appearance(){return getPreferences(MODE_PRIVATE).getInt("appearance",0);}
    private void chooseTheme(){
        android.app.Dialog dialog=new android.app.Dialog(this);
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout panel=box(true);
        panel.setBackground(shape(surface,26));
        panel.setPadding(dp(16),dp(20),dp(16),dp(16));
        TextView t=label("外观",20,ink,true);
        t.setPadding(dp(14),0,0,dp(14)); panel.addView(t);
        String[] options={"跟随系统","浅色","深色"};
        for(int i=0;i<3;i++){
            int index=i;
            boolean active=appearance()==i;
            TextView item=label(options[i],16,active?blue:ink,true);
            item.setBackground(ripple(active?tint:surface,14));
            item.setPadding(dp(14),dp(15),dp(14),dp(15));
            if(active)item.setCompoundDrawablesWithIntrinsicBounds(null,null,glyph("on",21,0xff3478ff),null);
            item.setOnClickListener(v->{
                dialog.dismiss();
                if(!active){
                    getPreferences(MODE_PRIVATE).edit().putInt("appearance",index).apply();
                    render();
                }
            });
            panel.addView(item,-1,-2);
        }
        dialog.setContentView(panel);
        dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        if(android.os.Build.VERSION.SDK_INT>=29) dialog.getWindow().getDecorView().setForceDarkAllowed(false);
        dialog.show();
        dialog.getWindow().setLayout(Math.min(dp(340),getResources().getDisplayMetrics().widthPixels-dp(36)),-2);
    }

    @Override public void onConfigurationChanged(Configuration config){
        super.onConfigurationChanged(config);
        render();
        if(panel)showDiagnostics();
    }

    @Override protected void onDestroy(){
        labels.shutdownNow();
        loader.shutdownNow();
        super.onDestroy();
    }

    private void render(){
        String query=searchInput==null?"":searchInput.getText().toString();
        boolean sys=showSystemCheck!=null && showSystemCheck.isChecked();
        int first=listView==null?0:listView.getFirstVisiblePosition();
        int offset=listView==null||listView.getChildCount()==0?0:listView.getChildAt(0).getTop();
        int previous=modeGroup==null?ID_MODE_WHITELIST:modeGroup.getCheckedRadioButtonId();
        boolean diag=diagnostics!=null&&diagnostics.isChecked();
        dark=appearance()==2 || (appearance()==0 && (getResources().getConfiguration().uiMode&48)==32);
        bg=color(0xfff3f4f8,0xff0d0e11); surface=color(0xffffffff,0xff1c1d21);
        ink=color(0xff17181d,0xfff5f5f7); sub=color(0xff696e79,0xffa6a9b3);
        blue=color(0xff1261ec,0xff77aaff); tint=color(0xffe6efff,0xff20365a);
        field=color(0xfff4f5f8,0xff282a30); line=color(0xffeff0f3,0xff2d2f35);
        var window=getWindow();
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        if(android.os.Build.VERSION.SDK_INT>=29)window.getDecorView().setForceDarkAllowed(false);
        if(android.os.Build.VERSION.SDK_INT>=30){
            window.setDecorFitsSystemWindows(false);
            window.getInsetsController().setSystemBarsAppearance(dark?0:24,24);
        }
        LinearLayout root=box(true);
        root.setGravity(Gravity.TOP);
        root.setBackgroundColor(bg);
        root.setFocusableInTouchMode(true);
        if(android.os.Build.VERSION.SDK_INT>=30)root.setOnApplyWindowInsetsListener((v,insets)->{
            Insets i=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
            v.setPadding(i.left,i.top,i.right,i.bottom);
            return WindowInsets.CONSUMED;
        });
        LinearLayout top=box(false);
        top.setPadding(dp(21),dp(12),dp(14),dp(14));
        LinearLayout title=box(true);
        LinearLayout headline=box(false);
        headline.addView(label("谷歌推送",27,ink,true));
        TextView ver=label("  "+BuildConfig.VERSION_NAME.split("-")[0],13,sub,true);
        ver.setPadding(0,dp(7),0,0);headline.addView(ver);
        title.addView(headline);
        statusText=label("",12,sub,false); statusText.setPadding(0,dp(5),0,0);
        title.addView(statusText);status();
        top.addView(title,grow());
        TextView inspect=action("诊断",this::showDiagnostics);
        var inspectLp=new LinearLayout.LayoutParams(-2,dp(44));inspectLp.rightMargin=dp(8);
        top.addView(inspect,inspectLp);
        ImageView theme=new ImageView(this);
        theme.setImageDrawable(glyph("theme",24,ink)); theme.setScaleType(ImageView.ScaleType.CENTER);
        theme.setContentDescription("外观");theme.setBackground(ripple(surface,23));
        theme.setOnClickListener(v->chooseTheme());
        top.addView(theme,dp(44),dp(44));root.addView(top,-1,-2);

        listView=new ListView(this);
        listView.setItemsCanFocus(true);
        listView.setDivider(null);listView.setVerticalScrollBarEnabled(false);
        listView.setSelector(new ColorDrawable(Color.TRANSPARENT));
        listView.setCacheColorHint(Color.TRANSPARENT);
        LinearLayout header=box(true);
        LinearLayout card=box(true);
        card.setPadding(dp(11),dp(14),dp(11),dp(3));card.setBackground(shape(surface,23));
        modeGroup=new RadioGroup(this);modeGroup.setOrientation(RadioGroup.HORIZONTAL);
        rbWhitelist=mode(ID_MODE_WHITELIST,"白名单","list");
        rbGlobal=mode(ID_MODE_GLOBAL,"全局放行","globe");
        rbGmsOnly=mode(ID_MODE_GMS_ONLY,"仅保活","shield");
        card.addView(modeGroup,-1,-2);
        caption=label("",13,sub,false);
        caption.setPadding(dp(5),dp(12),dp(5),dp(13));caption.setGravity(Gravity.CENTER);
        card.addView(caption,-1,-2);
        modeGroup.check(previous);describeMode();
        modeGroup.setOnCheckedChangeListener((group, checkedId) -> {
            describeMode();
            if (updatingUi || remotePrefs == null) return;
            int mode = Utils.MODE_WHITELIST;
            if (checkedId == ID_MODE_GLOBAL) mode = Utils.MODE_GLOBAL;
            else if (checkedId == ID_MODE_GMS_ONLY) mode = Utils.MODE_GMS_ONLY;
            remotePrefs.edit().putInt(Utils.KEY_WAKEUP_MODE, mode).apply();
            Toast.makeText(this, "模式已实时更新（无需重启）", Toast.LENGTH_SHORT).show();
        });
        View divider=new View(this);divider.setBackgroundColor(line);card.addView(divider,-1,1);
        LinearLayout logRow=box(false);
        logRow.setPadding(dp(6),dp(12),dp(4),dp(12));
        LinearLayout logText=box(true);
        logText.addView(label("命中统计",15,ink,true));
        TextView info=label("写入 LSPosed 日志，不含消息内容",12,sub,false);
        info.setPadding(0,dp(3),0,0); logText.addView(info);
        logRow.addView(logText,grow());
        diagnostics=new CheckBox(this);
        diagnostics.setContentDescription("命中统计");
        
        diagnostics.setButtonDrawable(states(toggle(true),toggle(false)));
        diagnostics.setBackground(null);
        diagnostics.setChecked(diag);
        diagnostics.setEnabled(false);
        diagnostics.setOnCheckedChangeListener((button, enabled) -> {
            if (!updatingUi && remotePrefs != null)
                remotePrefs.edit().putBoolean(Utils.KEY_DIAGNOSTICS, enabled).apply();
        });
        logRow.addView(diagnostics);logRow.setOnClickListener(v->diagnostics.performClick());
        card.addView(logRow,-1,-2);
        header.addView(card,-1,-2);
        LinearLayout toolbar=box(false);
        toolbar.setPadding(dp(6),dp(10),0,dp(4));
        countText=label("",17,ink,true);
        toolbar.addView(countText,grow());
        importPresetBtn=new Button(this);
        importPresetBtn.setText("恢复预设 (45)");
        importPresetBtn.setTextSize(13);importPresetBtn.setTextColor(blue);
        importPresetBtn.setPadding(dp(8),0,dp(6),0);
        importPresetBtn.setBackground(ripple(Color.TRANSPARENT,16));
        importPresetBtn.setEnabled(false);
        importPresetBtn.setOnClickListener(v -> {
            selectedPackages.clear();
            selectedPackages.addAll(Utils.DEFAULT_ALLOW_LIST);
            saveAllowList();
            applyFilter();
            Toast.makeText(this, "已恢复预设 45 个应用白名单并实时生效", Toast.LENGTH_SHORT).show();
        });
        toolbar.addView(importPresetBtn);
        header.addView(toolbar,-1,-2);
        LinearLayout filterRow=box(false);
        filterRow.setPadding(dp(13),dp(11),dp(13),dp(6));
        filterRow.setBackground(shape(surface,22));
        searchInput=new EditText(this);
        searchInput.setBackground(shape(field,16)); searchInput.setTextColor(ink);
        searchInput.setTextSize(14); searchInput.setHintTextColor(sub);
        searchInput.setPadding(dp(11),dp(10),dp(6),dp(10));
        searchInput.setHint("搜索应用或包名");
        searchInput.setCompoundDrawablesWithIntrinsicBounds(glyph("search",18,sub),null,null,null);
        searchInput.setCompoundDrawablePadding(dp(6));
        searchInput.setText(query);
        searchInput.setSingleLine(true);
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { applyFilter(); }
            @Override public void afterTextChanged(Editable s) {}
        });
        filterRow.addView(searchInput, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        showSystemCheck = new CheckBox(this);
        showSystemCheck.setText("系统应用");
        showSystemCheck.setButtonDrawable(null);
        showSystemCheck.setTextSize(13);showSystemCheck.setTextColor(colors(blue,sub));
        showSystemCheck.setPadding(dp(10),dp(10),dp(10),dp(10));
        showSystemCheck.setGravity(Gravity.CENTER);
        showSystemCheck.setBackground(states(ripple(tint,16),ripple(field,16)));
        showSystemCheck.setChecked(sys);
        showSystemCheck.setCompoundDrawablesWithIntrinsicBounds(states(glyph("on",16,0xff3478ff),glyph("off",16,sub)),null,null,null);
        showSystemCheck.setCompoundDrawablePadding(dp(4));
        ((LinearLayout.LayoutParams)searchInput.getLayoutParams()).rightMargin=dp(8);
        showSystemCheck.setOnCheckedChangeListener((btn, checked) -> applyFilter());
        filterRow.addView(showSystemCheck);
        GradientDrawable cap=shape(surface,0);
        float r=dp(22);cap.setCornerRadii(new float[]{r,r,r,r,0,0,0,0});filterRow.setBackground(cap);
        header.addView(filterRow,-1,-2);
        listView.addHeaderView(header,null,false);
        TextView empty=label("没有匹配的应用",14,sub,false);
        empty.setPadding(0,dp(22),0,dp(24));
        empty.setGravity(Gravity.CENTER);
        empty.setBackground(shape(surface,0));
        header.addView(empty,-1,-2);
        emptyState=empty;
        adapter=new AppListAdapter();listView.setAdapter(adapter);
        var lp=new LinearLayout.LayoutParams(-1,0,1);
        lp.setMargins(dp(14),0,dp(14),0);
        root.addView(listView,lp);
        setContentView(root);
        root.requestFocus();root.requestApplyInsets();
        setEnabledState(remotePrefs!=null);
        applyFilter();
        if(first>0)listView.setSelectionFromTop(first,offset);
    }

    private void setEnabledState(boolean enabled){
        diagnostics.setEnabled(enabled);
        rbWhitelist.setEnabled(enabled);rbGlobal.setEnabled(enabled);rbGmsOnly.setEnabled(enabled);
        importPresetBtn.setEnabled(enabled);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        render();
        loadInstalledAppsAsync();

        XposedServiceHelper.registerListener(new XposedServiceHelper.OnServiceListener() {
            @Override
            public void onServiceBind(@NonNull XposedService service) {
                runOnUiThread(() -> {
                    remotePrefs = service.getRemotePreferences(Utils.PREFS_GROUP);
                    int mode = remotePrefs.getInt(Utils.KEY_WAKEUP_MODE, Utils.MODE_WHITELIST);
                    Set<String> stored = remotePrefs.getStringSet(Utils.KEY_ALLOW_LIST, null);
                    selectedPackages.clear();
                    if (stored == null) {
                        selectedPackages.addAll(Utils.DEFAULT_ALLOW_LIST);
                        remotePrefs.edit()
                                .putInt(Utils.KEY_WAKEUP_MODE, mode)
                                .putStringSet(Utils.KEY_ALLOW_LIST, new HashSet<>(selectedPackages))
                                .apply();
                    } else {
                        selectedPackages.addAll(stored);
                    }
                    updatingUi = true;
                    diagnostics.setChecked(remotePrefs.getBoolean(Utils.KEY_DIAGNOSTICS, false));
                    diagnostics.setEnabled(true);
                    framework=service.getFrameworkName()+" 已连接  ·  API "+service.getApiVersion();
                    status();
                    rbWhitelist.setEnabled(true);
                    rbGlobal.setEnabled(true);
                    rbGmsOnly.setEnabled(true);
                    importPresetBtn.setEnabled(true);
                    if (mode == Utils.MODE_GLOBAL) modeGroup.check(ID_MODE_GLOBAL);
                    else if (mode == Utils.MODE_GMS_ONLY) modeGroup.check(ID_MODE_GMS_ONLY);
                    else modeGroup.check(ID_MODE_WHITELIST);
                    updatingUi = false;
                    applyFilter();
                    updatePanel();
                });
            }

            @Override
            public void onServiceDied(@NonNull XposedService service) {
                runOnUiThread(() -> {
                    remotePrefs = null;
                    diagnostics.setEnabled(false);
                    rbWhitelist.setEnabled(false);
                    rbGlobal.setEnabled(false);
                    rbGmsOnly.setEnabled(false);
                    importPresetBtn.setEnabled(false);
                    disconnected=true;
                    updatePanel();
                    status();
                });
            }
        });
    }

    // Only resolve labels for packages visible under the current system-app filter.
    // ApplicationInfo.loadLabel can map an entire APK resource table into our process.
    private final List<ApplicationInfo> pendingApps = new ArrayList<>();
    private final java.util.concurrent.ExecutorService labels = Executors.newSingleThreadExecutor();

    private void loadInstalledAppsAsync() {
        labels.execute(() -> {
            List<ApplicationInfo> apps = getPackageManager().getInstalledApplications(0);
            runOnUiThread(() -> {
                if (labels.isShutdown()) return;
                pendingApps.addAll(apps);
                resolveVisibleLabels();
            });
        });
    }

    private void resolveVisibleLabels() {
        if (pendingApps.isEmpty() || labels.isShutdown()) return;
        boolean includeSystem = showSystemCheck.isChecked();
        List<ApplicationInfo> batch = new ArrayList<>();
        for (ApplicationInfo ai : pendingApps) {
            if (includeSystem || (ai.flags & ApplicationInfo.FLAG_SYSTEM) == 0
                    || selectedPackages.contains(ai.packageName)) batch.add(ai);
        }
        if (batch.isEmpty()) return;
        pendingApps.removeAll(batch);
        labels.execute(() -> {
            PackageManager pm = getPackageManager();
            List<AppEntry> loaded = new ArrayList<>(batch.size());
            int mapped = 0;
            for (ApplicationInfo ai : batch) {
                if (labels.isShutdown()) return;
                CharSequence name = ai.loadLabel(pm);
                loaded.add(new AppEntry(ai.packageName, name == null ? ai.packageName : name.toString(),
                        (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0));
                // ART sees very little Java allocation for these file-backed mappings.
                // Give weakly held resources a chance to close between large batches.
                if (ai.nonLocalizedLabel == null && ai.labelRes != 0 && ++mapped == 48) {
                    Runtime.getRuntime().gc();
                    mapped = 0;
                }
            }
            runOnUiThread(() -> {
                if (labels.isShutdown()) return;
                allApps.addAll(loaded);
                applyFilter();
            });
        });
    }

    private void applyFilter() {
        resolveVisibleLabels();
        String query = searchInput.getText().toString().trim().toLowerCase(Locale.ROOT);
        boolean includeSys = showSystemCheck.isChecked();
        filteredApps.clear();
        for (AppEntry entry : allApps) {
            boolean checked = selectedPackages.contains(entry.packageName);
            if (!includeSys && entry.isSystem && !checked) {
                continue;
            }
            if (!query.isEmpty()) {
                if (!entry.label.toLowerCase(Locale.ROOT).contains(query)
                        && !entry.packageName.toLowerCase(Locale.ROOT).contains(query)) {
                    continue;
                }
            }
            filteredApps.add(entry);
        }
        filteredApps.sort(Comparator
                .comparing((AppEntry e) -> !selectedPackages.contains(e.packageName))
                .thenComparing(e -> e.label.toLowerCase(Locale.ROOT)));
        countText.setText("应用白名单  " + selectedPackages.size());
        emptyState.setVisibility(!allApps.isEmpty() && filteredApps.isEmpty() ? View.VISIBLE : View.GONE);
        adapter.notifyDataSetChanged();
    }

    private void saveAllowList() {
        if (remotePrefs != null) {
            remotePrefs.edit().putStringSet(Utils.KEY_ALLOW_LIST, new HashSet<>(selectedPackages)).apply();
        }
    }

    private final class AppListAdapter extends BaseAdapter {
        @Override public int getCount() { return filteredApps.size(); }
        @Override public Object getItem(int position) { return filteredApps.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override public View getView(int position,View convertView,ViewGroup parent){
            LinearLayout row;
            TextView titleTv,pkgTv;
            CheckBox cb;
            ImageView icon;
            if(convertView==null){
                row=box(false);row.setPadding(dp(15),dp(11),dp(16),dp(11));
                icon=new ImageView(SettingsActivity.this);
                row.addView(icon,dp(38),dp(38));
                LinearLayout col=box(true);
                col.setPadding(dp(12),0,dp(8),0);
                titleTv=label("",15,ink,true);single(titleTv);col.addView(titleTv);
                pkgTv=label("",12,sub,false);single(pkgTv);pkgTv.setPadding(0,dp(3),0,0);col.addView(pkgTv);
                row.addView(col,grow());
                cb=new CheckBox(SettingsActivity.this);
                cb.setButtonDrawable(states(glyph("on",23,0xff3478ff),glyph("off",23,color(0xffb9bec8,0xff696d78))));
                cb.setClickable(false);cb.setFocusable(false);
                row.addView(cb,dp(24),dp(26));
                row.setTag(new Object[]{titleTv,pkgTv,cb,icon});
            }else{
                row=(LinearLayout)convertView;
                Object[] holders=(Object[])row.getTag();
                titleTv=(TextView)holders[0];pkgTv=(TextView)holders[1];
                cb=(CheckBox)holders[2];icon=(ImageView)holders[3];
            }
            GradientDrawable base=shape(surface,0);
            if(position==getCount()-1){
                float r=dp(22);base.setCornerRadii(new float[]{0,0,0,0,r,r,r,r});
            }
            row.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x204478ff),base,null));
            AppEntry entry = filteredApps.get(position);
            titleTv.setText(entry.label.equals(entry.packageName) && entry.packageName.contains(".") ? entry.packageName.substring(entry.packageName.lastIndexOf('.')+1) : entry.label);
            pkgTv.setText(entry.packageName);
            cb.setChecked(selectedPackages.contains(entry.packageName));
            icon.setTag(entry.packageName);
            Drawable cached=icons.get(entry.packageName);
            icon.setImageDrawable(cached);
            if(cached==null && !loader.isShutdown()) loader.execute(()->{
                try {
                    Drawable image=getPackageManager().getApplicationIcon(entry.packageName);
                    icons.put(entry.packageName,image);
                    runOnUiThread(()->{
                        if(entry.packageName.equals(icon.getTag()))icon.setImageDrawable(image);
                    });
                } catch(PackageManager.NameNotFoundException ignored){}
            });
            row.setOnClickListener(v -> {
                if (remotePrefs == null) {
                    Toast.makeText(SettingsActivity.this, "请先在 LSPosed 中启用本模块", Toast.LENGTH_SHORT).show();
                    return;
                }
                if (selectedPackages.contains(entry.packageName)) {
                    selectedPackages.remove(entry.packageName);
                    cb.setChecked(false);
                } else {
                    selectedPackages.add(entry.packageName);
                    cb.setChecked(true);
                }
                saveAllowList();
                countText.setText("应用白名单  " + selectedPackages.size());
            });
            return row;
        }
    }

    private Snapshot result;
    private boolean reading, panel, fromAdb;
    private String readError;
    private android.widget.ScrollView diagnosticScroll;
    private LinearLayout cards;

    private TextView action(String name, Runnable click) {
        TextView t=label(name,14,blue,true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(12),dp(12),dp(12),dp(12));
        t.setBackground(ripple(tint,20));
        t.setOnClickListener(v->click.run());
        return t;
    }

    private void block(String title,String body) {
        LinearLayout group=box(true);
        group.setBackground(shape(surface,19));
        group.setPadding(dp(16),dp(14),dp(16),dp(14));
        group.addView(label(title,16,ink,true));
        TextView value=label(body,14,sub,false);
        value.setLineSpacing(dp(4),1);
        value.setPadding(0,dp(7),0,0);
        group.addView(value,-1,-2);
        var lp=new LinearLayout.LayoutParams(-1,-2);
        lp.bottomMargin=dp(10);
        cards.addView(group,lp);
    }

    private void showDiagnostics(){
        if(!panel && android.os.Build.VERSION.SDK_INT>=33)
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0,backHandler);
        panel=true;
        View home=findViewById(android.R.id.content);
        ((android.view.inputmethod.InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(home.getWindowToken(),0);
        LinearLayout page=box(true);
        page.setGravity(Gravity.TOP);page.setBackgroundColor(bg);
        if(android.os.Build.VERSION.SDK_INT>=30)page.setOnApplyWindowInsetsListener((v,in)->{
            Insets i=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(i.left,i.top,i.right,i.bottom);return WindowInsets.CONSUMED;
        });
        LinearLayout bar=box(false);bar.setPadding(dp(14),dp(9),dp(14),dp(12));
        bar.addView(action("返回",this::closeDiagnostics));
        TextView name=label("运行诊断",21,ink,true);name.setGravity(Gravity.CENTER);
        bar.addView(name,grow());
        bar.addView(action("检测",()->readSnapshot(false)));
        page.addView(bar,-1,-2);
        diagnosticScroll=new android.widget.ScrollView(this);
        cards=box(true);cards.setPadding(dp(14),0,dp(14),dp(18));
        diagnosticScroll.addView(cards,-1,-2);
        page.addView(diagnosticScroll,-1,-1);
        setContentView(page);page.requestApplyInsets();
        updatePanel();
    }

    private final android.window.OnBackInvokedCallback backHandler=this::closeDiagnostics;
    private void closeDiagnostics(){
        if(android.os.Build.VERSION.SDK_INT>=33)getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backHandler);
        panel=false;render();
    }
    @Override public void onBackPressed(){
        if(panel)closeDiagnostics();else super.onBackPressed();
    }


    private String runtimeConfig(Snapshot s,String proc){
        String c=s.config.get(s.pid.get(proc));
        if(c==null)return "\n暂无当前进程的配置记录";
        String expected="mode="+(modeGroup.getCheckedRadioButtonId()==ID_MODE_GLOBAL?"GLOBAL":
                modeGroup.getCheckedRadioButtonId()==ID_MODE_GMS_ONLY?"GMS_ONLY":"WHITELIST")
                +" allowList="+selectedPackages.size()+" diagnostics="+diagnostics.isChecked();
        String detail=c.replace("mode=WHITELIST","白名单").replace("mode=GMS_ONLY","仅 GMS")
                .replace("mode=GLOBAL","全局").replace("allowList=","· 名单 ")
                .replace("diagnostics=true","· 统计开").replace("diagnostics=false","· 统计关");
        return "\n"+detail+(remotePrefs!=null&&!c.equals(expected)?"\n记录与设置不同，请刷新，升级后需重启。":"");
    }

    private void updatePanel(){
        if(!panel||isDestroyed())return;
        cards.removeAllViews();
        String version=BuildConfig.VERSION_NAME;
        if(reading)block("正在读取系统状态…","单次检测，最长约 20 秒。");
        if(readError!=null)block("未取得新数据",readError);
        Snapshot s=result;
        if(s==null){
            block("按需检测","点击右上角「检测」申请 Root，只读检查当前进程、GMS 和 LSPosed 日志。不常驻，不上传，不记录消息正文。\n\n没有 Root 授权时，可从电脑生成 ADB 快照后读取。");
        }else{
            boolean old=System.currentTimeMillis()/1000-s.epoch>300;
            block("FCM  ·  "+s.connection,(fromAdb?"ADB 快照":"单次检测")+"  ·  "+s.date()+(old?"  ·  已过期，请刷新":"")
                +"\n主用户 GMS  PID "+s.pid.getOrDefault(Snapshot.GMS,"未知")+"  ·  登录失败 "+s.login+"\n"+s.freeze);
            block("系统框架",s.scope(Snapshot.SYS,version)+runtimeConfig(s,Snapshot.SYS));
            block("电量和性能",s.scope(Snapshot.PK,version)+runtimeConfig(s,Snapshot.PK));
            block("广播投递  ·  GMS 缓冲区",s.delivery()+"\n包含重试，成功不代表通知已显示。");
            block("延迟分布",s.timing());
            if(!s.issues.isEmpty()){
                List<String> issues=new ArrayList<>();
                for(String msg:s.issues){
                    String pkg=msg.split(" ")[0];
                    String area=remotePrefs==null?"策略未知":modeGroup.getCheckedRadioButtonId()==ID_MODE_GMS_ONLY?"仅 GMS":
                        modeGroup.getCheckedRadioButtonId()==ID_MODE_GLOBAL||selectedPackages.contains(pkg)?"当前已授权":"当前未授权";
                    issues.add(msg+" · "+area);
                    if(issues.size()>=8)break;
                }
                block("异常样本  ·  最多 8 项",String.join("\n",issues)+"\n停止状态和冻结不同。慢广播请核对应用启动和解冻记录。");
            }
            block("放行与解冻  ·  最近采样",s.stats());
            block("GMS 主进程退出  ·  最近 3 次",s.exits.isEmpty()?"暂无可读记录":s.exits.trim()+"\n系统历史可能包含重启前的记录。");
        }
        if(s!=null && s.otherModuleSeen)
            block("作用域检查","当前进程有其他 FCM 修复模块的运行日志。如遇重复放行，请在 LSPosed 中检查作用域。");
        block("已安装  ·  "+version,"设置服务 · "+(remotePrefs==null?"未连接":framework)+"\n系统历史和日志可能缺失。未知不代表失效，快照不会自动刷新。");
        cards.addView(action("读取电脑生成的 ADB 快照",()->readSnapshot(true)),-1,-2);
    }

    private void readSnapshot(boolean adb){
        if(reading)return;
        reading=true;readError=null;result=null;updatePanel();
        diagnosticScroll.scrollTo(0,0);
        new Thread(()->{
            Snapshot value=null; String failure="";
            try{
                String raw;
                if(adb){
                    java.io.File dir=getExternalFilesDir(null);
                    if(dir==null)throw new java.io.IOException();
                    try(var in=new java.io.FileInputStream(new java.io.File(dir,"fcm-snapshot.txt"))){raw=readLimited(in);}
                }else{
                    String cmd;
                    try(var in=getAssets().open("diagnose.sh")){cmd=readLimited(in);}
                    raw=collect(cmd.replace("\r","").trim());
                }
                value=Snapshot.parse(raw,BuildConfig.VERSION_NAME);
            }catch(Exception e){
                failure=e.getClass().getSimpleName();
                if(e instanceof IllegalStateException)failure+=" "+e.getMessage();
            }
            final String why=failure;
            Snapshot finalValue=value;
            runOnUiThread(()->{
                reading=false;fromAdb=adb;result=finalValue;
                if(result==null)readError=adb?"没有有效快照，请在电脑运行配套脚本。":"请核对 KernelSU 授权并重试，或读取 ADB 快照。\n检测状态 · "+why+"";
                updatePanel();
            });
        },"FCM-Diagnostic").start();
    }
    private static String readLimited(java.io.InputStream in)throws java.io.IOException{
        var bytes=new java.io.ByteArrayOutputStream();
        byte[] buf=new byte[4096]; int n;
        while((n=in.read(buf))!=-1){
            if(bytes.size()+n>262144)throw new java.io.IOException();
            bytes.write(buf,0,n);
        }
        return bytes.toString("UTF-8");
    }
    private static String collect(String cmd)throws Exception{
        Process proc=new ProcessBuilder("su","-c","/system/bin/sh").redirectErrorStream(false).start();
        var future=new java.util.concurrent.FutureTask<String>(()->readLimited(proc.getInputStream()));
        Thread reader=new Thread(future,"FCM-Reader");reader.setDaemon(true);reader.start();
        try{
            try(var stdin=proc.getOutputStream()){stdin.write((cmd+"\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));}
            if(!proc.waitFor(18,java.util.concurrent.TimeUnit.SECONDS))throw new java.util.concurrent.TimeoutException();
            if(proc.exitValue()!=0)throw new IllegalStateException("su="+proc.exitValue());
            return future.get(2,java.util.concurrent.TimeUnit.SECONDS);
        }finally{proc.destroyForcibly();proc.getInputStream().close();proc.getErrorStream().close();}
    }


    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }
}




