package vn.islanddrop;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.text.TextUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Danh sách app ngân hàng / ví do người dùng chọn: mở các app này thì tự tạm tắt Trợ năng của IslandDrop
 * (nhiều app ngân hàng từ chối chạy khi có dịch vụ Trợ năng bên thứ ba). Lần đầu: tự chọn sẵn các app
 * phổ biến ở Việt Nam MÀ MÁY CÓ CÀI; người dùng thêm / bỏ trong app.
 */
final class BankApps {

    private BankApps() {}

    private static final String KEY = "bank_pkgs", KEY_AUTO = "bank_auto";

    /** Gói app ngân hàng / ví phổ biến (sai hay thiếu cũng không sao: chỉ dùng để chọn sẵn). */
    private static final List<String> KNOWN = Arrays.asList(
            "com.mbmobile",                    // MB Bank
            "com.VCB",                         // Vietcombank
            "vn.com.techcombank.bb.app",       // Techcombank
            "com.vnpay.bidv",                  // BIDV SmartBanking
            "com.vietinbank.ipay",             // VietinBank iPay
            "com.vnpay.Agribank3g",            // Agribank
            "mobile.acb.com.vn",               // ACB ONE
            "com.tpb.mb.gprsandroid",          // TPBank
            "com.vnpay.vpbankonline",          // VPBank NEO
            "com.sacombank.ewallet",           // Sacombank Pay
            "com.vib.myvib2",                  // MyVIB
            "vn.shb.mbanking",                 // SHB
            "vn.com.msb.smartBanking",         // MSB
            "com.vnpay.hdbank",                // HDBank
            "xyz.be.cake",                     // Cake
            "com.mservice.momotransfer",       // MoMo
            "vn.com.vng.zalopay"               // ZaloPay
    );

    private static SharedPreferences p(Context c) {
        return c.getSharedPreferences(MainActivity.PREFS, Context.MODE_PRIVATE);
    }

    static boolean auto(Context c) {
        return p(c).getBoolean(KEY_AUTO, true);
    }

    static List<String> get(Context c) {
        String s = p(c).getString(KEY, null);
        if (s == null) {                       // lần đầu: chọn sẵn app phổ biến có cài trong máy
            List<String> out = new ArrayList<>();
            PackageManager pm = c.getPackageManager();
            for (String pkg : KNOWN) {
                try {
                    pm.getPackageInfo(pkg, 0);
                    out.add(pkg);
                } catch (PackageManager.NameNotFoundException ignored) {
                    // không cài
                }
            }
            set(c, out);
            return out;
        }
        List<String> out = new ArrayList<>();
        for (String x : s.split("\n")) if (!x.isEmpty()) out.add(x);
        return out;
    }

    static void set(Context c, List<String> pkgs) {
        p(c).edit().putString(KEY, TextUtils.join("\n", pkgs)).apply();
        cache = null;
    }

    private static List<String> cache;

    /** Gọi rất thường xuyên (mỗi lần đổi cửa sổ) nên giữ bản đệm trong bộ nhớ. */
    static boolean isBank(Context c, String pkg) {
        if (cache == null) cache = get(c);
        return cache.contains(pkg);
    }
}
