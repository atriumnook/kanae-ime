import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.UiAutomation;
import android.util.SparseArray;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.file.Files;
import java.util.concurrent.TimeoutException;

/**
 * 画面の内容を続けて答える。標準入力の1行(画面が静かになるのを待つミリ秒)ごとに、uiautomator dump --windows と同じ XML を返す。
 * uiautomator dump は1回ごとにプロセスを起動して必ず1秒待つので、何百回も読む試験では、時間のほとんどがその待ちになる。
 * device-check.py が、端末の上で動かす。
 */
public class ScreenReader {
    public static void main(String[] args) throws Exception {
        Class<?> wrapperClass = Class.forName("com.android.uiautomator.core.UiAutomationShellWrapper");
        Class<?> dumper = Class.forName("com.android.uiautomator.core.AccessibilityNodeInfoDumper");
        Class<?> displays = Class.forName("android.hardware.display.DisplayManagerGlobal");
        Object display = displays.getMethod("getInstance").invoke(null);
        PrintStream out = new PrintStream(System.out, false, "UTF-8");
        File file = new File("/data/local/tmp/screen.xml");
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in));
        out.println("READY");
        out.flush();
        for (String line; (line = in.readLine()) != null; ) {
            String problem = "";
            file.delete();
            try {
                // 打っている間は読み上げの仕組みを切っておくため、そのたびにつなぐ。1つのつなぎ役は1回しか使えない
                Object wrapper = wrapperClass.getConstructor().newInstance();
                wrapperClass.getMethod("connect").invoke(wrapper);
                try {
                    UiAutomation automation = (UiAutomation) wrapperClass.getMethod("getUiAutomation").invoke(wrapper);
                    AccessibilityServiceInfo info = automation.getServiceInfo();
                    info.flags |= AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
                    automation.setServiceInfo(info);
                    try {
                        automation.waitForIdle(Long.parseLong(line.trim()), 10000);
                    } catch (TimeoutException e) {
                        problem = "10秒待っても画面が静かにならない";
                    }
                    dumper.getMethod("dumpWindowsToFile", SparseArray.class, File.class, displays)
                        .invoke(null, automation.getWindowsOnAllDisplays(), file, display);
                } finally {
                    wrapperClass.getMethod("disconnect").invoke(wrapper);
                }
            } catch (Exception e) {
                problem = e + " / " + e.getCause();
            }
            byte[] xml = file.exists() ? Files.readAllBytes(file.toPath()) : new byte[0];
            out.println(xml.length + " " + problem.replace('\n', ' '));
            out.write(xml, 0, xml.length);
            out.flush();
        }
        System.exit(0);
    }
}
