package app.hed.hear;

oneway interface IHeard {
    /** [done] will not change. [open] is the paragraph that is being said. [behind] is in seconds. */
    void heard(String done, String open, int behind);
    void failed();
}
