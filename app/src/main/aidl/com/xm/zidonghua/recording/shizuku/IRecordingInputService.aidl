package com.xm.zidonghua.recording.shizuku;
import com.xm.zidonghua.recording.shizuku.IRecordingInputCallback;
import android.os.ParcelFileDescriptor;
import com.xm.zidonghua.recording.shizuku.ITouchPlaybackCallback;
interface IRecordingInputService {
    void destroy() = 16777114;
    int getUid() = 0;
    boolean probe() = 1;
    boolean start(int width, int height, int rotation, IRecordingInputCallback callback) = 2;
    void stop() = 3;
    String getFailureReason() = 4;
    String getProbeDetails() = 5;
    boolean play(in ParcelFileDescriptor data, int width, int height, ITouchPlaybackCallback callback) = 6;
    void stopPlayback() = 7;
}
