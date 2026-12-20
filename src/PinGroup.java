package com.local.mangareader;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

final class PinGroup {
    final float position;
    final List<Pin> pins = new ArrayList<>();

    private PinGroup(float position) {
        this.position = position;
    }

    static List<PinGroup> layout(List<Pin> pins, int lastPage, int trackWidth, int spacing) {
        List<Pin> ordered = new ArrayList<>(pins);
        ordered.sort(Comparator.comparingInt((Pin pin) -> pin.page).thenComparingDouble(pin -> pin.y));
        List<PinGroup> groups = new ArrayList<>();
        PinGroup group = null;
        for (Pin pin : ordered) {
            if (pin.page > lastPage) continue;
            float x = lastPage == 0 ? 0 : trackWidth * (pin.page / (float) lastPage);
            if (group == null || x - group.position >= spacing) {
                group = new PinGroup(x);
                groups.add(group);
            }
            group.pins.add(pin);
        }
        return groups;
    }
}
