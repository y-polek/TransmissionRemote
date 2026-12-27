package net.yupol.transmissionremote.app.transport.request;

import net.yupol.transmissionremote.app.server.Server;

import org.json.JSONArray;

final class TorrentIds {
    private TorrentIds() {}

    static String[] fromInts(int[] ids) {
        String[] result = new String[ids.length];
        for (int i = 0; i < ids.length; i++) result[i] = Integer.toString(ids[i]);
        return result;
    }

    static JSONArray encode(String[] ids, Server server) {
        JSONArray result = new JSONArray();
        for (String id : ids) {
            if (server != null && server.getBackend() == Server.Backend.DELUGE) {
                result.put(id);
            } else {
                result.put(Integer.parseInt(id));
            }
        }
        return result;
    }
}
