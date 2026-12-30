package org.telegram.utils.recorder.round;

/** Camera compensation is expressed in device-specific steps, gestures in EV. */
record RoundExposure(int min, int max, float step) {
    static final RoundExposure NONE = new RoundExposure(0, 0, 0);

    boolean supported() {
        return min <= 0 && max >= 0 && min < max && step > 0 && Float.isFinite(step);
    }

    int index(float ev) {
        return supported() ? Math.max(min, Math.min(max, Math.round(ev / step))) : 0;
    }
}
