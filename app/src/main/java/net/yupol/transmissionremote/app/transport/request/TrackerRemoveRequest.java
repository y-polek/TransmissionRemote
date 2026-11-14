package net.yupol.transmissionremote.app.transport.request;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public class TrackerRemoveRequest extends Request<Void> {

    private static final String TAG = TrackerRemoveRequest.class.getSimpleName();
    private String torrentId;
    private int trackerId;
    private String expectedUrl;

    public TrackerRemoveRequest(int torrentId, int trackerId) {
        this(Integer.toString(torrentId), trackerId);
    }

    public TrackerRemoveRequest(String torrentId, int trackerId) {
        super(Void.class);
        this.torrentId = torrentId;
        this.trackerId = trackerId;
    }

    public TrackerRemoveRequest(String torrentId, int trackerId, String expectedUrl) {
        this(torrentId, trackerId);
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
            args.put("trackerRemove", new JSONArray().put(trackerId));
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
