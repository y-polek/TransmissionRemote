package net.yupol.transmissionremote.app.transport.request;

import android.util.Log;

import net.yupol.transmissionremote.app.model.json.Torrent;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Collection;

public abstract class TorrentActionRequest extends Request<Void> {

    private static final String TAG = TorrentActionRequest.class.getSimpleName();

    private String method;
    private String[] torrentIds;

    public TorrentActionRequest(String method, int... torrentIds) {
        this(method, TorrentIds.fromInts(torrentIds));
    }

    public TorrentActionRequest(String method, String[] torrentIds) {
        super(Void.class);
        this.method = method;
        this.torrentIds = torrentIds;
    }

    @Override
    protected String getMethod() {
        return method;
    }

    @Override
    protected JSONObject getArguments() {
        JSONObject args = new JSONObject();

        JSONArray ids = TorrentIds.encode(torrentIds, getServer());

        try {
            args.put("ids", ids);
        } catch (JSONException e) {
            Log.e(TAG, "Failed to form arguments JSON object for '" + getMethod() + "' request", e);
        }
        return args;
    }

    public static String[] toIds(Collection<Torrent> torrents) {
        String[] ids = new String[torrents.size()];
        int i = 0;
        for (Torrent torrent : torrents) {
            ids[i++] = torrent.getStableId();
        }
        return ids;
    }
}
