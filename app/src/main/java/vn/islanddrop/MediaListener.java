package vn.islanddrop;

import android.content.ComponentName;
import android.graphics.Bitmap;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.service.notification.NotificationListenerService;

import java.util.List;

/**
 * Theo dõi bài nhạc đang phát (Spotify, YouTube Music, Zing MP3...) để hiện trên đảo.
 * Android chỉ cho đọc phiên phát nhạc khi app có quyền "Truy cập thông báo", nên dịch vụ này
 * là NotificationListenerService — nhưng KHÔNG đọc nội dung thông báo nào, chỉ dùng MediaSession.
 */
public class MediaListener extends NotificationListenerService {

    /** Trạng thái mới nhất (null = không có nhạc). Chỉ đọc/ghi trên luồng chính. */
    static MediaState current;

    private final Handler main = new Handler(Looper.getMainLooper());
    private MediaSessionManager msm;
    private MediaController controller;
    private ComponentName me;

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsListener =
            this::onSessions;

    private final MediaController.Callback callback = new MediaController.Callback() {
        @Override
        public void onPlaybackStateChanged(PlaybackState state) {
            // app khác có thể vừa bắt đầu phát: chọn lại phiên phù hợp nhất
            refreshSessions();
        }

        @Override
        public void onMetadataChanged(MediaMetadata metadata) {
            publish();
        }

        @Override
        public void onSessionDestroyed() {
            refreshSessions();
        }
    };

    @Override
    public void onListenerConnected() {
        try {
            msm = getSystemService(MediaSessionManager.class);
            me = new ComponentName(this, MediaListener.class);
            msm.addOnActiveSessionsChangedListener(sessionsListener, me, main);
            refreshSessions();
            L.i(this, "Nhạc: đã kết nối");
        } catch (RuntimeException ex) {
            L.i(this, "Nhạc: không đọc được phiên phát: " + ex);
        }
    }

    // ---------------------------------------------------------------- dẫn đường Google Maps (tuỳ chọn, mặc định tắt)

    static final String MAPS = "com.google.android.apps.maps";
    private String navKey;

    /**
     * CHỈ thông báo dẫn đường của Google Maps, và chỉ khi người dùng bật "Dẫn đường Google Maps".
     * Thông báo của mọi app khác bị bỏ qua ngay khi so tên gói — không đọc, không lưu.
     */
    @Override
    public void onNotificationPosted(android.service.notification.StatusBarNotification sbn) {
        if (!MAPS.equals(sbn.getPackageName()) || !SysEvents.on(this, "ev_maps")) return;
        android.app.Notification n = sbn.getNotification();
        boolean nav = android.app.Notification.CATEGORY_NAVIGATION.equals(n.category)
                || (n.flags & android.app.Notification.FLAG_ONGOING_EVENT) != 0;
        if (!nav) return;
        CharSequence title = n.extras.getCharSequence(android.app.Notification.EXTRA_TITLE);
        CharSequence text = n.extras.getCharSequence(android.app.Notification.EXTRA_TEXT);
        String label = (title == null ? "" : title.toString().trim());
        if (text != null && text.length() > 0) label = label.isEmpty() ? text.toString() : label + " · " + text;
        if (label.isEmpty()) return;
        Bitmap icon = null;
        try {
            android.graphics.drawable.Icon ic = n.getLargeIcon();
            if (ic != null) {
                android.graphics.drawable.Drawable d = ic.loadDrawable(this);
                if (d != null) {
                    int s = (int) (22 * getResources().getDisplayMetrics().density);
                    icon = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
                    android.graphics.Canvas cv = new android.graphics.Canvas(icon);
                    d.setBounds(0, 0, s, s);
                    d.draw(cv);
                }
            }
        } catch (RuntimeException ignored) {
            // không có mũi tên: dùng biểu tượng la bàn
        }
        navKey = sbn.getKey();
        DropService svc = DropService.instance;
        if (svc != null) svc.onNavigation(label, icon);
    }

    @Override
    public void onNotificationRemoved(android.service.notification.StatusBarNotification sbn) {
        if (navKey == null || !navKey.equals(sbn.getKey())) return;
        navKey = null;
        DropService svc = DropService.instance;
        if (svc != null) svc.onNavigation(null, null);
    }

    @Override
    public void onListenerDisconnected() {
        try {
            if (msm != null) msm.removeOnActiveSessionsChangedListener(sessionsListener);
        } catch (RuntimeException ignored) {
            // đã gỡ
        }
        setController(null);
        current = null;
        notifyService();
    }

    private void refreshSessions() {
        try {
            if (msm != null) onSessions(msm.getActiveSessions(me));
        } catch (RuntimeException ex) {
            L.i(this, "Nhạc: lỗi đọc phiên: " + ex);
        }
    }

    /** Ưu tiên phiên đang phát; không có thì phiên đầu danh sách (mới dùng nhất). */
    private void onSessions(List<MediaController> list) {
        MediaController pick = null;
        if (list != null) {
            for (MediaController c : list) {
                PlaybackState s = c.getPlaybackState();
                if (s != null && s.getState() == PlaybackState.STATE_PLAYING) {
                    pick = c;
                    break;
                }
            }
            if (pick == null && !list.isEmpty()) pick = list.get(0);
        }
        setController(pick);
        publish();
    }

    private void setController(MediaController c) {
        if (controller != null && (c == null || !controller.getSessionToken().equals(c.getSessionToken()))) {
            controller.unregisterCallback(callback);
            controller = null;
        }
        if (c != null && controller == null) {
            controller = c;
            controller.registerCallback(callback, main);
        }
    }

    private void publish() {
        MediaController c = controller;
        MediaState s = null;
        if (c != null) {
            MediaMetadata md = c.getMetadata();
            PlaybackState ps = c.getPlaybackState();
            String title = md == null ? null : md.getString(MediaMetadata.METADATA_KEY_TITLE);
            // chỉ hiện khi có bài thật (bỏ phiên rỗng của app đã dừng)
            boolean hasState = ps != null && ps.getState() != PlaybackState.STATE_NONE
                    && ps.getState() != PlaybackState.STATE_STOPPED
                    && ps.getState() != PlaybackState.STATE_ERROR;
            if (title != null && hasState) {
                String artist = md.getString(MediaMetadata.METADATA_KEY_ARTIST);
                if (artist == null) artist = md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
                Bitmap art = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
                if (art == null) art = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
                if (art == null) art = md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
                if (art == null && md.getDescription() != null) art = md.getDescription().getIconBitmap();
                if (art == null) art = localArt(md);
                // không có ảnh bìa trong máy (vd YouTube chỉ gửi link Internet): dùng icon app nhạc
                if (art == null) art = appIcon(c.getPackageName());
                s = new MediaState(c, c.getPackageName(), title, artist == null ? "" : artist, art,
                        ps.getState() == PlaybackState.STATE_PLAYING,
                        md.getLong(MediaMetadata.METADATA_KEY_DURATION),
                        ps.getPosition(), ps.getLastPositionUpdateTime(), ps.getPlaybackSpeed());
                String album = md.getString(MediaMetadata.METADATA_KEY_ALBUM);
                if (album != null) s.album = album;
            }
        }
        current = s;
        notifyService();
    }

    /** Ảnh bìa qua link nội bộ (content:// hoặc android.resource://). Không tải từ Internet. */
    private Bitmap localArt(MediaMetadata md) {
        for (String key : new String[]{MediaMetadata.METADATA_KEY_ALBUM_ART_URI,
                MediaMetadata.METADATA_KEY_ART_URI, MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI}) {
            String s = md.getString(key);
            if (s == null || !(s.startsWith("content://") || s.startsWith("android.resource://"))) continue;
            try (java.io.InputStream in = getContentResolver().openInputStream(android.net.Uri.parse(s))) {
                Bitmap b = android.graphics.BitmapFactory.decodeStream(in);
                if (b != null) return b;
            } catch (Exception ignored) {
                // link không đọc được
            }
        }
        return null;
    }

    private final java.util.Map<String, Bitmap> iconCache = new java.util.HashMap<>();

    private Bitmap appIcon(String pkg) {
        Bitmap cached = iconCache.get(pkg);
        if (cached != null) return cached;
        try {
            android.graphics.drawable.Drawable d = getPackageManager().getApplicationIcon(pkg);
            int s = (int) (96 * getResources().getDisplayMetrics().density / 3f * 2f);
            Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
            android.graphics.Canvas cv = new android.graphics.Canvas(b);
            d.setBounds(0, 0, s, s);
            d.draw(cv);
            iconCache.put(pkg, b);
            return b;
        } catch (Exception ex) {
            return null;
        }
    }

    private void notifyService() {
        DropService svc = DropService.instance;
        if (svc != null) svc.onMediaChanged();
    }
}
