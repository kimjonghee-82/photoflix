package kr.photoflix.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;

/** 새 앱 설치 진행 상황을 시스템에서 받는다 (다른 앱은 부를 수 없게 exported=false). */
public class InstallReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent ask = i.getParcelableExtra(Intent.EXTRA_INTENT);
            if (ask != null) c.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); // "설치하시겠습니까?" 창
        } else if (status != PackageInstaller.STATUS_SUCCESS) {
            MainActivity.installEvent(status == PackageInstaller.STATUS_FAILURE_ABORTED
                ? "설치를 취소했어요." : "설치하지 못했어요. (" + status + ")");
        }
    }
}
