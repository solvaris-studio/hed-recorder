package app.hed.hear;

import app.hed.hear.IHeard;

interface ILive {
    /** Listens to the recording that is being written in this folder, from [seconds] before its end. */
    void start(String models, String dir, int rate, int channels, int seconds, IHeard to);
}
