import com.xu.jianyi.MainActivity;
import java.lang.reflect.Method;
public class TestDetect {
    public static void main(String[] a) throws Exception {
        Method m = MainActivity.class.getDeclaredMethod("detect", String.class);
        m.setAccessible(true);
        String[][] cases = {
            {"你好世界", "zh-Hans"},
            {"Hello world", "en"},
            {"こんにちは", "ja"},
            {"今日はいい天気ですね", "ja"},
            {"我想去 Tokyo 玩", "zh-Hans"},
            {"I love 北京", "en"},
            {"ありがとう", "ja"},
            {"12345", "en"},
        };
        int pass = 0;
        for (String[] c : cases) {
            String got = (String) m.invoke(null, c[0]);
            boolean ok = got.equals(c[1]);
            if (ok) pass++;
            System.out.println((ok ? "PASS" : "FAIL") + " " + c[0] + " -> " + got + " (期望 " + c[1] + ")");
        }
        System.out.println(pass + "/" + cases.length + " 通过");
        System.exit(pass == cases.length ? 0 : 1);
    }
}
