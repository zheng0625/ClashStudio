package studio.clash.android;

import android.os.Looper;
import android.view.View;
import java.time.Duration;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.android.controller.ActivityController;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {34, 35}, qualifiers = "w390dp-h844dp")
public class StartupTest {
    @Test public void productionUsesAnIndependentWorkspace() throws Exception {
        android.app.Application app = org.robolectric.RuntimeEnvironment.getApplication();
        if (BuildConfig.PREVIEW) return;
        java.io.File dir = app.getNoBackupFilesDir();
        assertEquals("native-v1",dir.getName());
        assertTrue(dir.isDirectory());
        assertEquals("1.7",BuildConfig.VERSION_NAME);
    }
    @Test public void firstYamlImportAndReload() throws Exception {
        android.app.Application app = org.robolectric.RuntimeEnvironment.getApplication();
        java.io.File dir = java.nio.file.Files.createTempDirectory(app.getCacheDir().toPath(),"yaml-import").toFile();
        NativeApi api = new NativeApi(dir);
        String yaml = "proxies:\n  - {name: Fixture, type: socks5, server: example.invalid, port: 9}\nrules:\n  - MATCH,Fixture\n";
        org.json.JSONObject body = new org.json.JSONObject().put("source_type","file").put("title","local").put("yaml",yaml);
        NativeApi.Response imported = api.request("/api/subscriptions","POST",body);
        assertEquals(200,imported.status);
        String id = ((org.json.JSONObject)imported.data).getString("id");
        assertEquals(1,new NativeApi(dir).preview(id).getJSONObject("config").getJSONArray("proxies").length());
        assertEquals(422,api.request("/api/subscriptions","POST",body.put("yaml","proxies: [")).status);
        assertEquals(1,api.store.list().length());
    }
    @Test public void recoverInterruptedAppPolicy() throws Exception {
        android.app.Application app = org.robolectric.RuntimeEnvironment.getApplication();
        java.io.File dir = app.getNoBackupFilesDir();
        java.io.File journal = new java.io.File(dir,"pending-app-policy.json");
        java.io.File policy = new java.io.File(dir,"vpn-apps.json");
        org.json.JSONObject old = new org.json.JSONObject("{'mode':'EXCLUDE','exclude':['org.example.app'],'include':[]}");
        AtomicDocument.write(journal.toPath(),new org.json.JSONObject().put("apps",old).put("modules",new org.json.JSONArray())
            .put("format","clash-studio-apps-v1").put("id","").toString());
        AtomicDocument.write(policy.toPath(),old.put("mode","ALL").toString());
        WorkspaceRepository repo = new WorkspaceRepository(app);
        Workspace restored = repo.load("",new Workspace());
        assertFalse(restored.getPolicy().admits("org.example.app"));
        assertFalse(journal.exists());
        assertEquals(restored.getPolicy(),repo.load("",restored).getPolicy());
        java.nio.file.Files.delete(policy.toPath());
    }
    @Test public void bundledGeoDataInstallsBeforeFirstConnection() throws Exception {
        android.app.Application app = org.robolectric.RuntimeEnvironment.getApplication();
        java.io.File home = new java.io.File(app.getCacheDir(), "offline-geo-test");
        OfflineGeoData seed = new OfflineGeoData(home, name -> {
            try { return app.getAssets().open("geodata/" + name); }
            catch (java.io.IOException error) { throw new java.io.UncheckedIOException(error); }
        });
        seed.prepare();
        for(String name : new String[]{"Country.mmdb","GeoIP.dat","GeoSite.dat","ASN.mmdb"})
            assertTrue(new java.io.File(home,name).length()>0);
        java.io.File updated = new java.io.File(home,"Country.mmdb");
        java.nio.file.Files.write(updated.toPath(),new byte[]{1,2,3});
        seed.prepare();
        assertEquals(3L,updated.length());
        java.nio.file.Files.write(updated.toPath(),new byte[0]);
        seed.prepare();
        assertTrue(updated.length()>3);
        assertTrue(seed.verify().values().stream().allMatch(Boolean::booleanValue));
        java.nio.file.Files.write(updated.toPath(),new byte[]{1,2,3});
        assertFalse(seed.verify().get("Country.mmdb"));
        seed.refresh(false);
        assertTrue(seed.verify().get("Country.mmdb"));
    }

    @Test public void localNodeGridAndOfflineSampling() throws Exception {
        android.app.Application app = org.robolectric.RuntimeEnvironment.getApplication();
        StringBuilder yaml = new StringBuilder("proxies:\n");
        StringBuilder members = new StringBuilder();
        for (int i=0; i<100; i++) {
            String name = "HK-" + i;
            yaml.append("  - {name: ").append(name).append(", type: socks5, server: example.invalid, port: 9}\n");
            if (i>0) members.append(", ");
            members.append(name);
        }
        yaml.append("proxy-groups:\n  - name: test\n    type: select\n    proxies: [")
            .append(members).append("]\nrules:\n  - MATCH,test\n");
        NativeApi.open(app.getNoBackupFilesDir()).store.create("grid","file","",yaml.toString(),null);
        assertFalse(CoreRuntime.INSTANCE.uiSample(false).getBoolean("running"));
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            StudioModel model = new androidx.lifecycle.ViewModelProvider(controller.get()).get(StudioModel.class);
            for (int frame=0; frame<500 && !model.getReady(); frame++) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(17));
                Thread.sleep(5);
            }
            assertTrue(model.getReady());
            assertEquals(100,model.getWork().getTypes().size());
            for (String page : new String[]{"分应用代理", "自动化", "备份与迁移", "网络诊断", "运行日志", "地理数据", "分流预演"}) {
                model.navigate(4,page,"");
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(450));
                assertEquals(page,model.getScreen().getTitle());
                model.back();
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400));
            }
            model.navigate(1,"","");
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500));
            model.favorite("HK-0");
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400));
            assertTrue(model.getFavorites().contains("HK-0"));
        }
    }

    @Test public void restoreLegacyPreferences() throws Exception {
        org.robolectric.RuntimeEnvironment.getApplication().getSharedPreferences("v11",0)
            .edit().putInt("tone",99).putInt("labels",-1).putString("cards","x,4,0,0,1")
            .putBoolean("liveBlur",true).commit();
        launchThroughFirstDashboardFrame();
    }

    @Test public void traceOmitsMessages() {
        String trace = LaunchReportKt.launchTrace(new IllegalStateException("private", new RuntimeException("secret")));
        assertTrue(trace.contains("java.lang.RuntimeException"));
        assertFalse(trace.contains("private") || trace.contains("secret"));
    }

    @Test public void launchThroughFirstDashboardFrame() throws Exception {
        try (ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity activity = controller.get();
            View root = activity.getWindow().getDecorView();
            for (int frame = 0; frame < 60; frame++) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(17));
                Thread.sleep(5);
            }
            assertTrue(root.isShown());
            assertTrue(new androidx.lifecycle.ViewModelProvider(activity).get(StudioModel.class).getReady());
            StudioModel model = new androidx.lifecycle.ViewModelProvider(activity).get(StudioModel.class);
            for (int tab : new int[]{1, 2, 3, 4}) {
                model.navigate(tab, "", "");
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(85));
            }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(550));
            model.navigate(4, BuildConfig.PREVIEW ? "帧耗时检测" : "关于", "");
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400));
            model.back();
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400));
            assertEquals(4, model.getScreen().getPage());
            assertEquals("", model.getScreen().getTitle());
        }
    }
}
