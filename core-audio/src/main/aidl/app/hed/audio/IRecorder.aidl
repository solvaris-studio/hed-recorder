package app.hed.audio;

import app.hed.audio.IRecorderCallback;

interface IRecorder {
    Bundle status();
    void register(IRecorderCallback callback);
    void unregister(IRecorderCallback callback);
    void pause();
    void resume();
    void mark(long backMs, String text);
    void stop();
    /** Id of an AudioDeviceInfo, or 0 for the system's choice. */
    void setMicrophone(int deviceId);
    /** Finishes whatever an earlier crash left behind. */
    void recover();
    /** The same when nobody is looking: it also tells the owner that a recording was cut short. */
    void rescue();
    /** Brings the second copies of these recordings up to date after a change. */
    void sync(in String[] ids);
}
