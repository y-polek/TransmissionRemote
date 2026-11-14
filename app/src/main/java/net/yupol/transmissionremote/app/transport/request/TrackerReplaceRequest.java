package net.yupol.transmissionremote.app.transport.request;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public class TrackerReplaceRequest extends Request<Void> {

    private static final String TAG = TrackerReplaceRequest.class.getSimpleName();
    private String torrentId;
    private int trackerId;
    private String url;
    private String expectedUrl;

    public TrackerReplaceRequest(int torrentId, int trackerId, String url) {
        this(Integer.toString(torrentId), trackerId, url);
    }

    public TrackerReplaceRequest(String torrentId, int trackerId, String url) {
        super(Void.class);
        this.torrentId = torrentId;
        this.trackerId = trackerId;
        this.url = url;
    }

    public TrackerReplaceRequest(String torrentId, int trackerId, String url, String expectedUrl) {
        this(torrentId, trackerId, url);
        this.expectedUrl = expectedUrl;
    }

    @Override
    protected String getMethod() {
        return "torrent-set";
    }

    @Override
    protected JSONObject getArguments() {
        JSONObject args = new JSONObject();
        try {
            args.put("ids", TorrentIds.encode(new String[] { torrentId }, getServer()));
            args.put("trackerReplace", //new JSONArray().put(
                    new JSONArray()
                            .put(trackerId)
                            .put(url)
            //)
            );
            if (getServer() != null && getServer().getBackend() == net.yupol.transmissionremote.app.server.Server.Backend.DELUGE) {
                args.put("delugeTrackerUrl", expectedUrl);
            }
        } catch (JSONException e) {
            Log.e(TAG, "Error while creating json object", e);
            return null;
        }

        return args;
    }
}
