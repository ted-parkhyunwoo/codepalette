package com.example.legacy_swim_reader;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.samsung.android.sdk.healthdata.HealthConnectionErrorResult;
import com.samsung.android.sdk.healthdata.HealthConstants;
import com.samsung.android.sdk.healthdata.HealthData;
import com.samsung.android.sdk.healthdata.HealthDataResolver;
import com.samsung.android.sdk.healthdata.HealthDataStore;
import com.samsung.android.sdk.healthdata.HealthPermissionManager;
import com.samsung.android.sdk.healthdata.HealthResultHolder;

import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.Locale;
import java.util.Map;

public class MainActivity extends Activity {
    private final Handler main = new Handler(Looper.getMainLooper());
    private TextView output;
    private HealthDataStore store;
    private boolean connected = false;
    private boolean permitted = false;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(24, 24, 24, 24);

        TextView title = new TextView(this);
        title.setText("구형 Samsung Health SDK 수영 데이터 확인");
        title.setTextSize(20);
        root.addView(title);

        addButton(root, "1. 삼성 헬스 연결", v -> connect());
        addButton(root, "2. 운동 데이터 읽기 권한", v -> requestPermission());
        addButton(root, "3. 최근 수영 기록 읽기", v -> readLatestSwim());

        output = new TextView(this);
        output.setTextIsSelectable(true);
        output.setTextSize(13);
        output.setText("대기 중\n");
        ScrollView scroll = new ScrollView(this);
        scroll.addView(output);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, 0, 1f);
        params.topMargin = 16;
        root.addView(scroll, params);
        setContentView(root);
    }

    private void addButton(LinearLayout root, String label, View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(label);
        b.setOnClickListener(listener);
        root.addView(b);
    }

    private void log(String s) {
        main.post(() -> output.append("\n" + s));
    }

    private void connect() {
        if (store != null && connected) { log("이미 연결됨"); return; }
        log("연결 시도 중...");
        store = new HealthDataStore(this, new HealthDataStore.ConnectionListener() {
            @Override public void onConnected() {
                connected = true;
                log("삼성 헬스 연결 성공");
            }
            @Override public void onConnectionFailed(HealthConnectionErrorResult error) {
                connected = false;
                log("연결 실패: errorCode=" + error.getErrorCode() + ", resolution=" + error.hasResolution());
                if (error.hasResolution()) error.resolve(MainActivity.this);
            }
            @Override public void onDisconnected() {
                connected = false;
                permitted = false;
                log("삼성 헬스 연결 해제");
            }
        });
        store.connectService();
    }

    private void requestPermission() {
        if (!connected || store == null) { log("먼저 삼성 헬스에 연결하세요."); return; }
        HealthPermissionManager.PermissionKey key = new HealthPermissionManager.PermissionKey(
                HealthConstants.Exercise.HEALTH_DATA_TYPE,
                HealthPermissionManager.PermissionType.READ);
        HealthPermissionManager manager = new HealthPermissionManager(store);
        try {
            Map<HealthPermissionManager.PermissionKey, Boolean> status =
                    manager.isPermissionAcquired(Collections.singleton(key));
            if (Boolean.TRUE.equals(status.get(key))) {
                permitted = true;
                log("운동 데이터 읽기 권한이 이미 허용됨");
                return;
            }
            manager.requestPermissions(Collections.singleton(key), this)
                    .setResultListener(result -> {
                        Map<HealthPermissionManager.PermissionKey, Boolean> granted = result.getResultMap();
                        permitted = Boolean.TRUE.equals(granted.get(key));
                        log("권한 결과: " + (permitted ? "허용" : "미허용") + " / " + granted);
                    });
        } catch (Exception e) {
            log("권한 요청 오류: " + e);
        }
    }

    private void readLatestSwim() {
        if (!connected || store == null) { log("먼저 삼성 헬스에 연결하세요."); return; }
        if (!permitted) { log("먼저 운동 데이터 읽기 권한을 허용하세요."); return; }
        log("최근 운동 기록 조회 중...");
        String[] props = new String[] {
                HealthConstants.Exercise.EXERCISE_TYPE,
                HealthConstants.Exercise.START_TIME,
                HealthConstants.Exercise.END_TIME,
                HealthConstants.Exercise.DURATION,
                HealthConstants.Exercise.DISTANCE,
                HealthConstants.Exercise.CALORIE,
                HealthConstants.Exercise.ADDITIONAL,
                HealthConstants.Common.PACKAGE_NAME,
                HealthConstants.Common.UUID
        };
        HealthDataResolver.ReadRequest request = new HealthDataResolver.ReadRequest.Builder()
                .setDataType(HealthConstants.Exercise.HEALTH_DATA_TYPE)
                .setProperties(props)
                .setSort(HealthConstants.Exercise.START_TIME, HealthDataResolver.SortOrder.DESC)
                .setResultCount(0, 200)
                .build();
        try {
            new HealthDataResolver(store, null).read(request).setResultListener(result -> {
                try {
                    HealthData selected = null;
                    int scanned = 0;
                    for (HealthData item : result) {
                        scanned++;
                        String additional = item.getString(HealthConstants.Exercise.ADDITIONAL);
                        if (additional != null && (additional.contains("pool_length") || additional.contains("\"lengths\""))) {
                            selected = item;
                            break;
                        }
                    }
                    if (selected == null) {
                        log("수영 형식의 additional 데이터를 찾지 못함. 조회한 운동 수=" + scanned);
                        return;
                    }
                    final HealthData data = selected;
                    String start = formatTime(data.getLong(HealthConstants.Exercise.START_TIME));
                    String end = formatTime(data.getLong(HealthConstants.Exercise.END_TIME));
                    String additional = data.getString(HealthConstants.Exercise.ADDITIONAL);
                    log("===== 가장 최근 수영 기록 =====");
                    log("UUID: " + data.getString(HealthConstants.Common.UUID));
                    log("운동 유형: " + data.getInt(HealthConstants.Exercise.EXERCISE_TYPE));
                    log("시작: " + start);
                    log("종료: " + end);
                    log("거리(m): " + data.getFloat(HealthConstants.Exercise.DISTANCE));
                    log("운동 시간(ms): " + data.getLong(HealthConstants.Exercise.DURATION));
                    log("칼로리: " + data.getFloat(HealthConstants.Exercise.CALORIE));
                    log("출처 패키지: " + data.getString(HealthConstants.Common.PACKAGE_NAME));
                    log("----- ADDITIONAL 원본 -----");
                    log(additional == null ? "(null)" : additional);
                } catch (Exception e) {
                    log("결과 처리 오류: " + e);
                } finally {
                    result.close();
                }
            });
        } catch (Exception e) {
            log("운동 조회 오류: " + e);
        }
    }

    private String formatTime(long millis) {
        if (millis <= 0) return "(없음)";
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.KOREA).format(new Date(millis));
    }

    @Override protected void onDestroy() {
        if (store != null) store.disconnectService();
        super.onDestroy();
    }
}
