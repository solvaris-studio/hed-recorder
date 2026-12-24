package app.hed.audio;

oneway interface IRecorderCallback {
    void onStatus(in Bundle status);
}
