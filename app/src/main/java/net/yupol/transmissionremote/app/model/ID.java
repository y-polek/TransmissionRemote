package net.yupol.transmissionremote.app.model;

public interface ID {
    int getId();

    default String getStableId() {
        return Integer.toString(getId());
    }
}
