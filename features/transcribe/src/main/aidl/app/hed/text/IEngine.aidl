package app.hed.text;

import android.os.Bundle;

/** The sound is a file of 16 kHz mono samples. Places in it are counted in samples. */
interface IEngine {
    /** Empty when it is ready, or what went wrong. */
    String load(String model, String vad, int threads);
    /** From [from] on, for a few minutes: where the next look begins, how many stretches of speech, then their ends, then the ends of the pieces to transcribe. */
    int[] plan(String pcm, int from);
    /** Null when it was stopped. */
    Bundle words(String pcm, int from, int to, String hint);
    oneway void stop();
}
