package com.example.healthconnect_swim_reader

import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private const val BG = "#F3F5F9"
private const val CARD = "#FFFFFF"
private const val CARD_LINE = "#D9DEE7"
private const val ACCENT = "#1E5AA8"
private const val INK = "#222B38"
private const val SUB = "#7A8594"
private const val WHITE_TXT = "#FFFFFF"

class MainActivity : ComponentActivity() {

    private class Stats(
        val distances: List<DistanceRecord>,
        val calories: List<TotalCaloriesBurnedRecord>,
        val heartSamples: List<HeartRateRecord.Sample>
    ) {
        val meters: Double get() = distances.sumOf { it.distance.inMeters }
        val kcal: Double get() = calories.sumOf { it.energy.inKilocalories }
        val bpm: List<Long> get() = heartSamples.map { it.beatsPerMinute }
    }

    private lateinit var client: HealthConnectClient
    private lateinit var statusView: TextView
    private lateinit var monthTitle: TextView
    private lateinit var calendarBox: LinearLayout
    private lateinit var monthBox: LinearLayout
    private lateinit var detailBox: LinearLayout

    private val zone: ZoneId = ZoneId.systemDefault()
    private var month: YearMonth = YearMonth.now(zone)
    private var selected: LocalDate? = null
    private val sessionsByDay = mutableMapOf<LocalDate, MutableList<ExerciseSessionRecord>>()
    private val statsCache = mutableMapOf<String, Stats>()

    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm").withZone(zone)
    private val clockFmt = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(zone)
    private val ampmFmt = DateTimeFormatter.ofPattern("a h:mm", Locale.KOREAN).withZone(zone)

    private val readPermissions: Set<String> = setOf(
        HealthPermission.getReadPermission(ExerciseSessionRecord::class),
        HealthPermission.getReadPermission(DistanceRecord::class),
        HealthPermission.getReadPermission(HeartRateRecord::class),
        HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class)
    )

    private val requestPermissions = registerForActivityResult(
        PermissionController.createRequestPermissionResultContract()
    ) { granted ->
        if (granted.containsAll(readPermissions)) {
            lifecycleScope.launch { loadAll() }
        } else {
            statusView.text = "일부 권한이 허용되지 않았습니다."
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor(BG))
        }

        // 상단: 제목 + 상태 + 새로고침
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor(ACCENT))
            setPadding(dp(20), dp(40), dp(20), dp(14))
        }
        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        titleRow.addView(TextView(this).apply {
            text = "운동 기록"
            textSize = 26f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        titleRow.addView(pill("새로고침") { requestOrReload() })
        top.addView(titleRow)
        statusView = TextView(this).apply {
            text = "연결 중..."
            textSize = 13f
            setTextColor(Color.parseColor("#D6E4FF"))
            setPadding(0, dp(4), 0, 0)
        }
        top.addView(statusView)
        root.addView(top)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(32))
        }

        // 월 이동
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        nav.addView(arrow("‹") {
            month = month.minusMonths(1); selected = null; renderCalendar(); renderDetail()
        })
        monthTitle = TextView(this).apply {
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor(INK))
        }
        nav.addView(monthTitle, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        nav.addView(arrow("›") {
            month = month.plusMonths(1); selected = null; renderCalendar(); renderDetail()
        })
        content.addView(nav)

        monthBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        content.addView(monthBox, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, top = 10))

        calendarBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(Color.WHITE, 22)
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        content.addView(calendarBox, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, top = 10))

        detailBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(detailBox, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, top = 18))

        val scroll = ScrollView(this).apply { addView(content) }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)

        renderCalendar()
        renderDetail()

        val status = HealthConnectClient.getSdkStatus(this)
        if (status != HealthConnectClient.SDK_AVAILABLE) {
            statusView.text = "Health Connect를 사용할 수 없습니다. (status=$status)"
            return
        }
        client = HealthConnectClient.getOrCreate(this)
        lifecycleScope.launch {
            if (hasPermissions()) loadAll() else statusView.text = "권한을 허용해 주세요."
        }
    }

    // ---------- 공통 헬퍼 ----------

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radiusDp: Int, strokeColor: String? = null): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(color)
            if (strokeColor != null) setStroke(dp(1), Color.parseColor(strokeColor))
        }

    private fun lp(w: Int, h: Int, top: Int = 0): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(w, h).apply { topMargin = dp(top) }

    private fun weightLp(h: Int = ViewGroup.LayoutParams.WRAP_CONTENT): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(0, h, 1f)

    private fun pill(label: String, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label
        textSize = 13f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(Color.parseColor(ACCENT))
        background = rounded(Color.WHITE, 16, "#D9DEE7")
        setPadding(dp(12), dp(6), dp(12), dp(6))
        setOnClickListener { onClick() }
    }

    private fun arrow(label: String, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label
        textSize = 26f
        gravity = Gravity.CENTER
        setTextColor(Color.parseColor(INK))
        setPadding(dp(16), 0, dp(16), dp(4))
        setOnClickListener { onClick() }
    }

    private fun text(
        value: String,
        size: Float,
        color: String = INK,
        bold: Boolean = false
    ): TextView = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(Color.parseColor(color))
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun isSwim(code: Int) =
        code == ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL ||
            code == ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_OPEN_WATER

    private fun typeName(code: Int): String = when (code) {
        ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL -> "수영장 수영"
        ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_OPEN_WATER -> "오픈워터 수영"
        ExerciseSessionRecord.EXERCISE_TYPE_WALKING -> "걷기"
        ExerciseSessionRecord.EXERCISE_TYPE_RUNNING, ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL -> "러닝"
        ExerciseSessionRecord.EXERCISE_TYPE_BIKING, ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY -> "자전거"
        ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING -> "근력 운동"
        ExerciseSessionRecord.EXERCISE_TYPE_WEIGHTLIFTING -> "웨이트"
        ExerciseSessionRecord.EXERCISE_TYPE_YOGA -> "요가"
        ExerciseSessionRecord.EXERCISE_TYPE_PILATES -> "필라테스"
        ExerciseSessionRecord.EXERCISE_TYPE_HIKING -> "등산"
        ExerciseSessionRecord.EXERCISE_TYPE_ELLIPTICAL -> "일립티컬"
        ExerciseSessionRecord.EXERCISE_TYPE_ROWING, ExerciseSessionRecord.EXERCISE_TYPE_ROWING_MACHINE -> "로잉"
        ExerciseSessionRecord.EXERCISE_TYPE_STAIR_CLIMBING, ExerciseSessionRecord.EXERCISE_TYPE_STAIR_CLIMBING_MACHINE -> "계단 오르기"
        ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT -> "기타 운동"
        else -> "운동 (코드 $code)"
    }

    private fun meterText(m: Double): String = "%,.0f".format(m)

    private fun paceText(meters: Double, minutes: Long): String {
        if (meters <= 0.0 || minutes <= 0L) return "-"
        val secPer100 = (minutes * 60.0) / (meters / 100.0)
        val s = secPer100.toLong()
        return "%02d'%02d\"".format(s / 60, s % 60)
    }

    // ---------- 권한 / 데이터 ----------

    private fun requestOrReload() {
        if (!::client.isInitialized) return
        lifecycleScope.launch {
            if (hasPermissions()) loadAll() else requestPermissions.launch(readPermissions)
        }
    }

    private suspend fun hasPermissions(): Boolean =
        client.permissionController.getGrantedPermissions().containsAll(readPermissions)

    private suspend fun loadAll() {
        statusView.text = "기록 불러오는 중..."
        try {
            val now = Instant.now()
            val sessions = client.readRecords(
                ReadRecordsRequest(
                    ExerciseSessionRecord::class,
                    TimeRangeFilter.between(now.minus(Duration.ofDays(365)), now),
                    ascendingOrder = false,
                    pageSize = 1000
                )
            ).records
            sessionsByDay.clear()
            sessions.forEach { s ->
                sessionsByDay.getOrPut(s.startTime.atZone(zone).toLocalDate()) { mutableListOf() }.add(s)
            }
            statusView.text = "최근 1년 운동 ${sessions.size}건"
            renderCalendar()
            renderDetail()
        } catch (e: Exception) {
            statusView.text = "조회 오류: $e"
        }
    }

    private suspend fun statsFor(s: ExerciseSessionRecord): Stats {
        val key = "${s.startTime}-${s.exerciseType}"
        statsCache[key]?.let { return it }
        val range = TimeRangeFilter.between(s.startTime, s.endTime)
        val distances = client.readRecords(
            ReadRecordsRequest(DistanceRecord::class, range, ascendingOrder = true, pageSize = 1000)
        ).records
        val calories = client.readRecords(
            ReadRecordsRequest(TotalCaloriesBurnedRecord::class, range, ascendingOrder = true, pageSize = 1000)
        ).records
        val heart = client.readRecords(
            ReadRecordsRequest(HeartRateRecord::class, range, ascendingOrder = true, pageSize = 1000)
        ).records
        return Stats(distances, calories, heart.flatMap { it.samples }).also { statsCache[key] = it }
    }

    // ---------- 달력 ----------

    /** 달력 위 월간 요약 박스. 일간 요약과 같은 스타일. */
    private fun renderMonthSummary() {
        monthBox.removeAllViews()
        val target = month
        val list = sessionsByDay.filterKeys { YearMonth.from(it) == target }.values.flatten()
            .sortedBy { it.startTime }
        val header = "${target.year}년 ${target.monthValue}월"

        if (list.isEmpty()) {
            monthBox.addView(TextView(this).apply {
                text = "$header · 운동 기록 없음"
                textSize = 13f
                setTextColor(Color.parseColor(SUB))
                background = rounded(Color.WHITE, 14, CARD_LINE)
                setPadding(dp(14), dp(12), dp(14), dp(12))
            })
            return
        }

        lifecycleScope.launch {
            val stats = list.map { statsFor(it) }
            if (month != target) return@launch
            val totalMin = list.sumOf { Duration.between(it.startTime, it.endTime).toMinutes() }
            val totalM = stats.sumOf { it.meters }
            val totalKcal = stats.sumOf { it.kcal }
            val swimDays = list.filter { isSwim(it.exerciseType) }
                .map { it.startTime.atZone(zone).toLocalDate() }.toSet().size

            monthBox.removeAllViews()
            val box = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(Color.WHITE, 14, CARD_LINE)
                setPadding(dp(14), dp(12), dp(14), dp(12))
            }
            box.addView(text("월간 요약", 14f, INK, bold = true))
            val row = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(6), 0, 0)
            }
            row.addView(metricCell("수영일", "${swimDays}일"), weightLp())
            row.addView(metricCell("운동", "${list.size}건"), weightLp())
            row.addView(metricCell("시간", "${totalMin}분"), weightLp())
            row.addView(metricCell("거리", "%.1f km".format(totalM / 1000.0)), weightLp())
            row.addView(metricCell("칼로리", "%,.0f".format(totalKcal)), weightLp())
            box.addView(row)
            monthBox.addView(box)
        }
    }

    private fun renderCalendar() {
        renderMonthSummary()
        monthTitle.text = "${month.year}년 ${month.monthValue}월"
        calendarBox.removeAllViews()

        val weekHeader = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("일", "월", "화", "수", "목", "금", "토").forEachIndexed { i, d ->
            weekHeader.addView(TextView(this).apply {
                text = d
                gravity = Gravity.CENTER
                textSize = 12f
                setTextColor(Color.parseColor(if (i == 0) ACCENT else SUB))
            }, weightLp())
        }
        calendarBox.addView(weekHeader)

        val days = month.lengthOfMonth()
        val offset = month.atDay(1).dayOfWeek.value % 7
        val rows = (offset + days + 6) / 7
        for (r in 0 until rows) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (c in 0 until 7) {
                val dayNum = r * 7 + c - offset + 1
                if (dayNum < 1 || dayNum > days) {
                    row.addView(View(this), weightLp(dp(40)))
                } else {
                    row.addView(dayCell(month.atDay(dayNum), c), weightLp(dp(40)))
                }
            }
            calendarBox.addView(row)
        }
    }

    private fun dayCell(date: LocalDate, col: Int): LinearLayout {
        val list = sessionsByDay[date].orEmpty()
        val today = LocalDate.now(zone)
        val isSel = date == selected
        val hasSwim = list.any { isSwim(it.exerciseType) }

        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setOnClickListener {
                selected = date
                renderCalendar()
                renderDetail()
            }
            addView(TextView(context).apply {
                text = date.dayOfMonth.toString()
                gravity = Gravity.CENTER
                textSize = 14f
                typeface = if (isSel || date == today || hasSwim) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setTextColor(
                    when {
                        isSel -> Color.parseColor(WHITE_TXT)
                        hasSwim || date == today -> Color.parseColor(ACCENT)
                        col == 0 -> Color.parseColor(ACCENT)
                        else -> Color.parseColor(INK)
                    }
                )
                // 선택한 날: 진한 원 / 수영한 날: 연한 원 (선택 표시와 겹치지 않게 색 구분)
                background = when {
                    isSel -> rounded(Color.parseColor(ACCENT), 18)
                    hasSwim -> rounded(Color.parseColor("#DCE6F7"), 18)
                    else -> null
                }
                layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
            })
        }
    }

    // ---------- 선택한 날 요약 ----------

    private fun renderDetail() {
        detailBox.removeAllViews()
        val date = selected
        if (date == null) {
            detailBox.addView(text("날짜를 누르면 그날의 운동 기록이 보입니다.", 13f, SUB).apply {
                setPadding(dp(4), dp(8), dp(4), dp(8))
            })
            return
        }
        val list = sessionsByDay[date].orEmpty().sortedBy { it.startTime }
        val dateLine = "${date.monthValue}월 ${date.dayOfMonth}일 (${date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.KOREAN)})"

        if (list.isEmpty()) {
            detailBox.addView(text(dateLine, 15f, SUB, bold = true))
            detailBox.addView(text("이 날의 운동 기록이 없습니다.", 14f, SUB).apply { setPadding(0, dp(8), 0, 0) })
            return
        }

        lifecycleScope.launch {
            val pairs = list.map { it to statsFor(it) }
            if (selected != date) return@launch
            detailBox.removeAllViews()

            val totalMin = list.sumOf { Duration.between(it.startTime, it.endTime).toMinutes() }
            val totalM = pairs.sumOf { it.second.meters }
            val totalKcal = pairs.sumOf { it.second.kcal }

            // 일간 요약 + 회차 행을 하나의 묶음 박스로 (행 사이 구분선)
            val box = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(Color.WHITE, 14, CARD_LINE)
            }
            val head = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(10))
            }
            head.addView(text(dateLine, 14f, INK, bold = true))
            val stats = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(6), 0, 0)
            }
            stats.addView(metricCell("운동", "${list.size}건"), weightLp())
            stats.addView(metricCell("시간", "${totalMin}분"), weightLp())
            stats.addView(metricCell("거리", "${meterText(totalM)} m"), weightLp())
            stats.addView(metricCell("칼로리", "%,.0f".format(totalKcal)), weightLp())
            head.addView(stats)
            box.addView(head)
            pairs.forEachIndexed { i, (s, st) ->
                box.addView(View(this@MainActivity).apply {
                    setBackgroundColor(Color.parseColor(CARD_LINE))
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
                    setMargins(dp(14), 0, dp(14), 0)
                })
                box.addView(summaryCard(i + 1, s, st))
            }
            detailBox.addView(box, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, top = 4))
        }
    }

    private fun summaryCard(index: Int, s: ExerciseSessionRecord, st: Stats): LinearLayout {
        val minutes = Duration.between(s.startTime, s.endTime).toMinutes()
        // 한 줄 컴팩트: 왼쪽 회차·시간, 오른쪽 거리·시간. 탭하면 상세 팝업.
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
            isClickable = true
            setOnClickListener { showDetailPopup(index, s, st) }
        }
        card.addView(text("${index}회차 · ${ampmFmt.format(s.startTime)}", 13f, SUB, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val right = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
        }
        right.addView(text(if (st.distances.isEmpty()) "-" else meterText(st.meters), 18f, INK, bold = true))
        right.addView(text(" m", 12f, SUB, bold = true))
        right.addView(text("  ·  ${minutes}분", 13f, SUB))
        // 누를 수 있다는 표시: 파란 원형 화살표
        right.addView(TextView(this).apply {
            text = "›"
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor(ACCENT))
            background = rounded(Color.parseColor("#DCE6F7"), 14)
        }, LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginStart = dp(10) })
        card.addView(right)
        // 누를 때 물결 효과
        card.foreground = android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(Color.parseColor("#331E5AA8")), null, null
        )
        return card
    }

    // ---------- 상세 팝업 ----------

    private fun metricCell(label: String, value: String): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        addView(text(label, 12f, SUB))
        addView(text(value, 18f, INK, bold = true).apply { setPadding(0, dp(2), 0, 0) })
    }

    private fun showDetailPopup(index: Int, s: ExerciseSessionRecord, st: Stats) {
        val minutes = Duration.between(s.startTime, s.endTime).toMinutes()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(Color.parseColor(BG), 24)
            setPadding(dp(22), dp(22), dp(22), dp(14))
        }

        box.addView(text("${index}회차 · ${ampmFmt.format(s.startTime)} ~ ${timeFmt.format(s.endTime)}", 13f, SUB, bold = true))
        box.addView(text(typeName(s.exerciseType), 22f, INK, bold = true).apply { setPadding(0, dp(2), 0, dp(10)) })

        val big = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
        }
        big.addView(text(if (st.distances.isEmpty()) "-" else meterText(st.meters), 50f, INK, bold = true))
        big.addView(text(" m", 20f, SUB, bold = true).apply { setPadding(0, 0, 0, dp(8)) })
        box.addView(big)

        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(12), 0, 0) }
        row1.addView(metricCell("운동 시간", "${minutes}분"), weightLp())
        row1.addView(metricCell("평균 페이스(100m)", paceText(st.meters, minutes)), weightLp())
        row1.addView(metricCell("칼로리", if (st.calories.isEmpty()) "-" else "%,.0f kcal".format(st.kcal)), weightLp())
        box.addView(row1)

        val bpm = st.bpm
        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(12), 0, 0) }
        row2.addView(metricCell("평균 심박", if (bpm.isEmpty()) "-" else "%.0f bpm".format(bpm.average())), weightLp())
        row2.addView(metricCell("최대 심박", if (bpm.isEmpty()) "-" else "${bpm.max()} bpm"), weightLp())
        row2.addView(metricCell("랩", "${s.laps.size}개"), weightLp())
        box.addView(row2)

        // 심박 카드
        val hrCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(Color.WHITE, 20)
            setPadding(dp(14), dp(14), dp(14), dp(12))
        }
        hrCard.addView(text("심박 추이", 15f, INK, bold = true))
        if (st.heartSamples.isEmpty()) {
            hrCard.addView(text("심박 기록이 없습니다.", 13f, SUB).apply { setPadding(0, dp(8), 0, dp(8)) })
        } else {
            hrCard.addView(
                HeartRateChart(this, st.heartSamples, s.startTime.toEpochMilli(), s.endTime.toEpochMilli(), clockFmt, resources.displayMetrics.density),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(190)).apply { topMargin = dp(6) }
            )
            val labels = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(6), 0, 0) }
            labels.addView(text("Min ${bpm.min()}", 14f, "#3E7CD6", bold = true), weightLp())
            labels.addView(text("Avg %.0f".format(bpm.average()), 14f, SUB, bold = true).apply { gravity = Gravity.CENTER }, weightLp())
            labels.addView(text("Max ${bpm.max()}", 14f, ACCENT, bold = true).apply { gravity = Gravity.END }, weightLp())
            hrCard.addView(labels)
        }
        box.addView(hrCard, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, top = 16))

        // 랩: 있을 때만 표시
        if (s.laps.isNotEmpty()) {
            val lapCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(Color.WHITE, 20)
                setPadding(dp(14), dp(14), dp(14), dp(12))
            }
            lapCard.addView(text("랩", 15f, INK, bold = true))
            s.laps.forEachIndexed { i, lap ->
                val len = lap.length?.inMeters?.let { "%.0f m".format(it) } ?: "-"
                val secs = Duration.between(lap.startTime, lap.endTime).seconds
                lapCard.addView(text("${i + 1}.  $len  ·  ${secs}초", 14f, INK).apply { setPadding(0, dp(4), 0, dp(4)) })
            }
            box.addView(lapCard, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, top = 12))
        }

        box.addView(text(
            "영법·휴식 구간은 삼성 헬스가 헬스커넥트로 보내지 않아 표시할 수 없습니다.",
            11f, SUB
        ).apply { setPadding(0, dp(12), 0, 0) })
        box.addView(text("출처: ${s.metadata.dataOrigin.packageName}", 11f, SUB))

        val dialog = AlertDialog.Builder(this)
            .setView(ScrollView(this).apply { addView(box) })
            .create()
        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        box.addView(pill("닫기") { dialog.dismiss() }.apply {
            gravity = Gravity.CENTER
        }, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, top = 12))
        dialog.show()
    }
}

/** 시간대별 심박 추이 차트. 평균선(점선)과 그라데이션 면을 그린다. */
private class HeartRateChart(
    context: Context,
    samples: List<HeartRateRecord.Sample>,
    private val startMs: Long,
    private val endMs: Long,
    private val fmt: DateTimeFormatter,
    private val density: Float
) : View(context) {

    private val points = samples.sortedBy { it.time }
    private val lineColor = Color.parseColor("#D64545")

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = lineColor
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E3E7EE")
        strokeWidth = 1f * density
    }
    private val avgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#7A8594")
        strokeWidth = 1.2f * density
        style = Paint.Style.STROKE
        pathEffect = DashPathEffect(floatArrayOf(8f * density, 6f * density), 0f)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#7A8594")
        textSize = 11f * density
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (points.isEmpty()) return

        val padL = 36f * density
        val padR = 8f * density
        val padT = 14f * density
        val padB = 22f * density
        val w = width - padL - padR
        val h = height - padT - padB
        if (w <= 0f || h <= 0f) return

        val minB = (points.minOf { it.beatsPerMinute } - 5).coerceAtLeast(30)
        val maxB = points.maxOf { it.beatsPerMinute } + 5
        val range = (maxB - minB).coerceAtLeast(1)
        val span = (endMs - startMs).coerceAtLeast(1)

        fun xOf(t: Long): Float = padL + w * ((t - startMs).toFloat() / span).coerceIn(0f, 1f)
        fun yOf(b: Double): Float = padT + h * (1f - ((b - minB).toFloat() / range))

        for (i in 0..3) {
            val v = minB + range * i / 3.0
            val y = yOf(v)
            canvas.drawLine(padL, y, width - padR, y, gridPaint)
            canvas.drawText("%.0f".format(v), 0f, y + 4f * density, labelPaint)
        }

        val avg = points.map { it.beatsPerMinute }.average()
        val avgY = yOf(avg)
        canvas.drawLine(padL, avgY, width - padR, avgY, avgPaint)

        val line = Path()
        val area = Path()
        points.forEachIndexed { i, p ->
            val x = xOf(p.time.toEpochMilli())
            val y = yOf(p.beatsPerMinute.toDouble())
            if (i == 0) {
                line.moveTo(x, y)
                area.moveTo(x, padT + h)
                area.lineTo(x, y)
            } else {
                line.lineTo(x, y)
                area.lineTo(x, y)
            }
        }
        area.lineTo(xOf(points.last().time.toEpochMilli()), padT + h)
        area.close()

        fillPaint.shader = LinearGradient(
            0f, padT, 0f, padT + h,
            Color.argb(90, 214, 69, 69), Color.argb(0, 214, 69, 69),
            Shader.TileMode.CLAMP
        )
        canvas.drawPath(area, fillPaint)
        canvas.drawPath(line, linePaint)

        labelPaint.textAlign = Paint.Align.LEFT
        canvas.drawText(fmt.format(Instant.ofEpochMilli(startMs)), padL, height - 4f * density, labelPaint)
        labelPaint.textAlign = Paint.Align.CENTER
        canvas.drawText(fmt.format(Instant.ofEpochMilli(startMs + span / 2)), padL + w / 2, height - 4f * density, labelPaint)
        labelPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(fmt.format(Instant.ofEpochMilli(endMs)), padL + w, height - 4f * density, labelPaint)
    }
}

