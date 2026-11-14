package net.yupol.transmissionremote.app.torrentdetails;

import net.yupol.transmissionremote.app.model.limitmode.LimitMode;
import net.yupol.transmissionremote.app.model.limitmode.RatioLimitMode;

public class RatioLimitModeAdapter extends LimitModeAdapter {
    private final boolean deluge;

    public RatioLimitModeAdapter() {
        this(false);
    }

    public RatioLimitModeAdapter(boolean deluge) {
        this.deluge = deluge;
    }

    @Override
    public int getCount() {
        return RatioLimitMode.values().length - (deluge ? 1 : 0);
    }

    @Override
    public LimitMode getItem(int position) {
        return RatioLimitMode.values()[position + (deluge ? 1 : 0)];
    }
}
