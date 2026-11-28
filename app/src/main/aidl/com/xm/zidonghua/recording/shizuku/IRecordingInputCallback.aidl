package com.xm.zidonghua.recording.shizuku;
oneway interface IRecordingInputCallback {
    void onTouch(long eventTimeMs, int action, in int[] ids, in float[] xs, in float[] ys);
    void onError();
}
