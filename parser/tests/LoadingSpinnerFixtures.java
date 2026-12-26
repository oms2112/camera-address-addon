package org.delivery.overlaytest;

/** Checks for recognising Smile Master's page loader from node boxes. */
public final class LoadingSpinnerFixtures {
    private static int checks;

    public static void main(String[] args) {
        // From the driver's 집하완료 diagnostic: rings 175x171 and 237x233 centred at (539, 1199) on 1080x2340.
        int[][] spinner = {
                box(539, 1199, 175, 171), box(539, 1199, 175, 171), box(539, 1199, 237, 233), box(539, 1199, 237, 233),
                box(539, 1199, 175, 171), box(539, 1199, 237, 233), box(539, 1199, 237, 233), box(539, 1199, 175, 171)};
        check(LoadingSpinner.matches(spinner, 1080, 2340), "the 집하완료 loader is recognised");
        check(LoadingSpinner.matches(new int[][]{box(540, 1034, 111, 108), box(540, 1034, 150, 148),
                box(540, 1034, 111, 108), box(540, 1034, 150, 148)}, 1080, 2340), "a smaller loader mid-animation is recognised");
        // The loaded page: cards and buttons, not concentric.
        int[][] page = {box(826, 687, 231, 295), box(826, 687, 231, 295), box(826, 686, 231, 292),
                box(539, 1112, 389, 200), box(539, 1175, 389, 73), box(539, 1509, 343, 380)};
        check(!LoadingSpinner.matches(page, 1080, 2340), "a loaded page is not a loader");
        check(!LoadingSpinner.matches(new int[][]{box(539, 1199, 175, 171), box(539, 1199, 237, 233),
                box(539, 1199, 175, 171)}, 1080, 2340), "three rings are not enough");
        check(!LoadingSpinner.matches(new int[][]{box(200, 1199, 175, 171), box(200, 1199, 237, 233),
                box(200, 1199, 175, 171), box(200, 1199, 237, 233)}, 1080, 2340), "rings off the centre are not the loader");
        check(!LoadingSpinner.matches(new int[][]{box(539, 300, 175, 171), box(539, 300, 237, 233),
                box(539, 300, 175, 171), box(539, 300, 237, 233)}, 1080, 2340), "rings near the top are not the loader");
        check(!LoadingSpinner.matches(new int[][]{box(539, 1199, 300, 120), box(539, 1199, 300, 120),
                box(539, 1199, 300, 120), box(539, 1199, 300, 120)}, 1080, 2340), "wide boxes are not rings");
        check(!LoadingSpinner.matches(new int[0][], 1080, 2340), "nothing is not a loader");
        System.out.println(checks + " loading spinner checks passed");
    }

    private static int[] box(int cx, int cy, int w, int h) {
        return new int[]{cx - w / 2, cy - h / 2, cx - w / 2 + w, cy - h / 2 + h};
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        checks++;
    }
}
