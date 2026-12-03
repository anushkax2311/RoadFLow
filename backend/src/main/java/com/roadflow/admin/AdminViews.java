package com.roadflow.admin;

import com.roadflow.rfi.Role;
import java.time.Instant;
import java.util.List;

public final class AdminViews {

    private AdminViews() {}

    public record UserView(long id, String username, String fullName, Role role, boolean active,
            boolean roleLocked) {}

    /** {@code jumpAt} and {@code backTo} describe a realignment; null if there is none. */
    public record PackageView(String code, String name, String start, String end,
            String jumpAt, String backTo) {}

    /** {@code waitHours} is the curing time before the next layer; 0 means none. */
    public record LayerView(String code, String name, int seq, int waitHours) {}

    /** Layers are listed bottom of the road first. A minimum length of 0 means none. */
    public record SetupView(List<PackageView> packages, List<LayerView> layers,
            boolean layerOrderLocked, int minLengthM) {}

    public record ChangeView(Instant at, String who, String what, String field, String oldValue,
            String newValue) {}
}
