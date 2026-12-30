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
 * 画面の読み取りを続けて受け付ける。標準入力の1行(画面が静かになるのを待つミリ秒)ごとに、uiautomator dump --windows と同じ XML を返す。
 * uiautomator dump は1回ごとにプロセスを起動し、必ず1秒待つので、試験の時間のほとんどを占める。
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
            long t0 = System.nanoTime();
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
                        problem = "idle timeout";
                    }
                    dumper.getMethod("dumpWindowsToFile", SparseArray.class, File.class, displays)
                        .invoke(null, automation.getWindowsOnAllDisplays(), file, display);
                } finally {
                    wrapperClass.getMethod("disconnect").invoke(wrapper);
                }
            } catch (Exception e) {
                problem = "error " + e + " / " + e.getCause();
            }
            byte[] xml = file.exists() ? Files.readAllBytes(file.toPath()) : new byte[0];
            out.println(xml.length + " " + (System.nanoTime() - t0) / 1000000 + " " + problem.replace('\n', ' '));
            out.write(xml, 0, xml.length);
            out.flush();
        }
        System.exit(0);
    }
}
