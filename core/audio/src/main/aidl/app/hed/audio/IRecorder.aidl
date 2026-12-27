package app.hed.audio;

import app.hed.audio.IRecorderCallback;

interface IRecorder {
    Bundle status();
    void register(IRecorderCallback callback);
    void unregister(IRecorderCallback callback);
    void pause();
    void resume();
    /** Returns the frame of the marker, or -1 when nothing is recorded. */
    long mark(long backMs, String text);
    /** This moment, for a note that is written in a while. -1 when nothing is recorded. */
    long place();
    /** Both return at once, and do nothing when that recording is not the one that runs. */
    void name(String id, String title, String folder);
    void note(String id, long frame, String text);
    /** Whether the notification may say what the recording is called. Until somebody says so it does not. */
    void showNames(boolean on);
    void stop();
    /** Stops a recording that was started by mistake. It goes to the trash, and can be brought back. */
    void discard();
    /** Id of an AudioDeviceInfo, or 0 for the system's choice. */
    void setMicrophone(int deviceId);
    /** Finishes whatever an earlier crash left behind. */
    void recover();
    /** The same when nobody is looking: it also tells the owner that a recording was cut short. */
    void rescue();
    /** Brings the second copies of these recordings up to date after a change. */
    void sync(in String[] ids);
    /** Whether anything asked of the recorder is still being saved. */
    boolean saving();
}
