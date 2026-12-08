package io.github.guest01.aldotwidget.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import androidx.glance.appwidget.updateAll
import io.github.guest01.aldotwidget.data.api.AldotException
import io.github.guest01.aldotwidget.widget.UsageWidget
import io.github.guest01.aldotwidget.work.RefreshScheduling
import io.github.guest01.aldotwidget.work.RefreshWorker
import io.github.guest01.aldotwidget.work.SessionKeepAlive
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * 백그라운드 갱신에서 로그인이 처음 만료됐을 때만 알린다.
 * 사용자가 앱·위젯을 보고 있을 때(fromBackground=false)는 화면에 이미 "로그인 필요"가 보이므로 보내지 않고,
 * 이미 만료 상태였다면 같은 알림을 반복하지 않는다.
 */
internal fun shouldNotifyNeedLogin(previous: SyncStatus, current: SyncStatus, fromBackground: Boolean) =
    fromBackground && current == SyncStatus.NEED_LOGIN && previous != SyncStatus.NEED_LOGIN

/** [planPrimaryFollow]의 결과 (v1.4.2) */
internal data class PrimaryFollow(
    /** 새로 따라갈 대표회선. 그냥 보던 회선을 두어도 되면 null */
    val line: UsageLine?,
    /** 이번 응답의 대표회선 entrId. 저장해 두었다가 다음 조회에서 바뀌었는지 본다 */
    val key: String?,
    /** 예전 알아 둔 대표회선과 달라졌는지 */
    val changed: Boolean,
)

/**
 * 통신사에서 대표회선을 바꿨는지 보고, 새로고침할 때 새 대표회선으로 따라갈지 정한다 (v1.4.2).
 *
 * 앱은 마지막 조회에서 알게 된 대표회선([lastPrimaryKey])을 기억해 둔다. 이번 응답의 대표회선이 그와 다르면
 * 사용자가 통신사 사이트에서 대표회선을 바꿈 것이니, 보던 회선에 머물지 않고 새 대표회선으로 넘어간다.
 * 처음 알아낸 대표회선(lastPrimaryKey가 null)은 기록만 해서, 업데이트 직후 열었을 때 보던 회선을
 * 갑자기 바꾸지 않는다.
 *
 * @param shownEntrId 이번 조회로 받은 회선(이미 그 회선이면 따로 조회하지 않아도 된다)
 */
internal fun planPrimaryFollow(lastPrimaryKey: String?, lines: List<UsageLine>, shownEntrId: String?): PrimaryFollow {
    val primary = primaryLine(lines)
    val key = normalizeLineKey(primary?.entrId)
    val old = normalizeLineKey(lastPrimaryKey)
    if (old == null || key == null || key == old) return PrimaryFollow(line = null, key = key, changed = false)
    return PrimaryFollow(
        line = primary.takeIf { key != normalizeLineKey(shownEntrId) },
        key = key,
        changed = true,
    )
}

/** 위젯을 눌러 앱을 열 때 그 위젯의 회선으로 화면을 바꾼 결과 (v1.2.2) */
enum class WidgetLineOpen {
    /** 받아 둔 사용량으로 바로 바꿨다 (조회하지 않았다) */
    CACHED,

    /** 받아 둔 값이 없어 그 회선의 사용량을 조회하며 바꿨다 */
    FETCHED,

    /** 회선 목록에 그 회선이 없어 바꾸지 못했다 */
    NOT_FOUND,
}

/**
 * "조회 → 저장 → 위젯 다시 그리기"와 로그인 유지를 맡는 곳.
 * 앱 화면의 새로고침, 위젯 버튼, 자동 갱신(주기 작업), 안전망 알람이 모두 여기를 거친다.
 * 결과에 따라 자동 갱신과 알람을 등록·취소하고, 필요하면 재로그인 알림을 보낸다.
 */
class UsageSync(
    private val context: Context,
    private val repository: UsageGateway,
    private val store: UsageStateStore,
    private val settings: SyncSettings,
    private val scheduler: RefreshScheduling,
    private val keepAlive: SessionKeepAlive,
    private val notifier: Notifier,
    private val refreshLog: RefreshLog,
    /** 홈 화면 위젯 다시 그리기. 단위 시험에서 부른 횟수를 세려고 바꿔 끼울 수 있게 열어 둔다 (v1.2.1) */
    private val widgetUpdater: suspend () -> Unit = { UsageWidget().updateAll(context) },
    /** 새로고침 작업 예약. 단위 시험에서는 WorkManager 없이 부른 값만 모은다 (v1.3.0) */
    private val enqueueRefresh: (Set<String>?) -> Unit = { RefreshWorker.enqueueNow(context, it) },
    /** 지금 인터넷에 연결돼 있는지. 단위 시험(Robolectric)에서는 늘 연결된 것으로 바꿔 끼운다 (v1.3.0) */
    private val online: () -> Boolean = { isOnline(context) },
) {
    // 화면과 위젯 버튼이 동시에 눌려도 조회는 한 번에 하나씩
    private val mutex = Mutex()

    // 위젯에 지정된 다른 회선들을 이어서 조회하는 일 (v1.2.0)
    private val widgetLineSync = WidgetLineSync()

    /** @param fromBackground 자동 갱신(주기 작업)에서 불렸는지 */
    suspend fun refresh(fromBackground: Boolean = false): SyncStatus = mutex.withLock { refreshLocked(fromBackground) }

    /**
     * 백그라운드 작업([RefreshWorker])이 한 번 도는 동안 "갱신 중" 표시를 맡는다 (v1.2.1).
     *
     * 위젯 버튼으로 건 갱신은 작업에 맡기는데, 그 작업이 이미 돌고 있으면 [RefreshWorker.enqueueNow]의
     * KEEP이 새 작업을 만들지 않고 기존 작업에 합친다. 기존 작업은 자기가 시작할 때의 표시 시각만 지우므로,
     * 합쳐진 요청이 새로 건 표시가 저장소에 그대로 남아 위젯이 "갱신 중"에서 멈춘다.
     * 그래서 한 번짜리 작업은 끝나는 시점에 남아 있는 표시를 한 번 더 지우고 위젯을 다시 그린다.
     *
     * @param targetEntrIds 위젯에서 체크한 회선들 (v1.3.0). 비어 있으면 앱 화면·주기 갱신처럼 전체를 받는다
     */
    suspend fun workerRefresh(fromBackground: Boolean, targetEntrIds: List<String> = emptyList()): SyncStatus = try {
        if (targetEntrIds.isEmpty()) refresh(fromBackground = fromBackground)
        else refreshLines(fromBackground = fromBackground, targetEntrIds = targetEntrIds)
    } finally {
        // 주기 작업(자동 갱신)은 사용자가 건 표시의 주인이 아니므로 건드리지 않는다
        if (!fromBackground) withContext(NonCancellable) {
            clearAnyRefreshing()
            updateWidgets()
        }
    }

    /**
     * 화면에서 다른 회선을 골랐을 때. 고른 회선의 사용량을 바로 가져와서 저장하고 위젯도 다시 그린다.
     * 3초 제한(RefreshPolicy)은 두지 않는다: 회선을 바꾸면 새 값이 바로 보여야 한다.
     * 조회에 실패하면 고른 회선을 저장하지 않는다 (보고 있던 회선의 값을 그대로 둔다).
     */
    suspend fun selectLine(entrId: String): SyncStatus = mutex.withLock {
        val stored = store.state.first()
        val target = normalizeLineKey(entrId)
        if (target != null && stored.selectedEntrId == target && stored.status == SyncStatus.OK && stored.snapshot != null) {
            return@withLock stored.status
        }
        val started = System.currentTimeMillis()
        store.update { it.copy(refreshingSince = started, refreshingLines = emptySet()) }
        updateWidgets()
        try {
            refreshLocked(fromBackground = false, requestedEntrId = target)
        } finally {
            // 취소나 예상 못 한 예외로 빠져나가면 "갱신 중" 표시가 남아 위젯이 로딩에서 멈춘다.
            // 다른 작업이 새로 건 표시를 지우지 않도록, 내가 건 표시일 때만 지운다
            clearRefreshing(started)
        }
    }

    /**
     * 홈 화면 위젯을 눌러 앱을 열 때, 그 위젯에 지정된 회선으로 앱 화면을 바로 바꿔 연다 (v1.2.2).
     *
     * 그 회선의 사용량을 이미 받아 두었으면 네트워크를 기다리지 않고 그 값으로 바로 바꾼다.
     * 받아 둔 값이 없으면 그 회선의 사용량을 바로 조회한다([selectLine]).
     */
    suspend fun openWidgetLine(entrId: String): WidgetLineOpen {
        val key = normalizeLineKey(entrId) ?: return WidgetLineOpen.NOT_FOUND
        if (applyCachedLine(key)) {
            // 진행 중인 조회는 시작할 때의 회선으로 결과를 저장하므로, 그것이 끝난 뒤에 한 번 더 반영한다.
            // (조회는 락을 잡고 있으므로 락을 얻은 시점에는 그 조회가 이미 끝나 있다)
            mutex.withLock { applyCachedLine(key) }
            updateWidgets()
            return WidgetLineOpen.CACHED
        }
        // 아직 그 회선의 사용량을 받은 적이 없다: 그 회선을 바로 조회한다
        val line = store.state.first().lines.firstOrNull { normalizeLineKey(it.entrId) == key }
            ?: return WidgetLineOpen.NOT_FOUND
        selectLine(line.entrId)
        return WidgetLineOpen.FETCHED
    }

    /** 받아 둔 그 회선의 사용량으로 화면 상태를 바꾼다. 받아 둔 값이 없으면 아무것도 하지 않고 false */
    private suspend fun applyCachedLine(key: String): Boolean {
        if (store.state.first().showingLine(key) == null) return false
        store.update { current -> current.showingLine(key) ?: current }
        return true
    }

    /**
     * 조회 한 번을 "갱신 중" 표시 정리까지 책임지고 끝낸다 (v1.2.1).
     *
     * 위젯 회선을 이어서 받는 동안 오류가 나거나 화면이 닫혀 취소돼도, 위젯이 계속 "갱신 중"에 머물지 않도록
     * 어떤 경로로 끝나든 표시를 지우고 위젯을 다시 그린다.
     */
    private suspend fun refreshLocked(fromBackground: Boolean, requestedEntrId: String? = null): SyncStatus {
        // 이 조회를 시작할 때의 표시 시각. 내가 건 표시일 때만 지운다 (다른 작업이 새로 건 표시를 지우지 않게)
        val startedRefreshing = store.state.first().refreshingSince
        try {
            return refreshState(fromBackground, requestedEntrId)
        } finally {
            clearRefreshing(startedRefreshing)
            // 회선 하나가 받아질 때마다 그리지만, 실패·취소로 끝난 경우에도 이번 상태를 반영해 둔다
            withContext(NonCancellable) { updateWidgets() }
        }
    }

    /** 지금 걸려 있는 "갱신 중" 표시를 지운다. 취소된 코루틴에서도 반드시 실행한다 */
    private suspend fun clearAnyRefreshing() = withContext(NonCancellable) {
        runCatching {
            store.update { state ->
                if (state.refreshingSince == null && state.refreshingLines.isEmpty()) state
                else state.copy(refreshingSince = null, refreshingLines = emptySet())
            }
        }.onFailure { Log.w(TAG, "clearing refreshing flag failed", it) }
    }

    /** 내가 건 "갱신 중" 표시만 지운다. 취소된 코루틴에서도 반드시 실행한다 */
    private suspend fun clearRefreshing(started: Long?) {
        withContext(NonCancellable) {
            runCatching {
                store.update { state ->
                    if (state.refreshingSince == started) state.copy(refreshingSince = null, refreshingLines = emptySet())
                    else state
                }
            }.onFailure { Log.w(TAG, "clearing refreshing flag failed", it) }
        }
    }

    /** @param requestedEntrId 회선을 바꾸려고 고른 entrId. 있으면 저장된 선택 대신 이것을 조회하고, 성공해야 저장한다 */
    private suspend fun refreshState(fromBackground: Boolean, requestedEntrId: String? = null): SyncStatus {
        if (settings.demoMode()) return demoRefresh()
        val stored = store.state.first()
        val previous = stored.status
        val status = try {
            extendSessionIfDue()
            val fetch = repository.fetchUsage(requestedEntrId ?: stored.selectedEntrId)
            // v1.4.2: 통신사 사이트에서 대표회선을 바꿨으면 새로고침한 화면도 새 대표회선으로 따라간다.
            // 앱에서 회선을 직접 고른 조회(selectLine)는 고른 회선을 그대로 보여 주고 대표회선만 기억해 둔다
            val follow = if (requestedEntrId == null) planPrimaryFollow(stored.lastPrimaryKey, fetch.lines, fetch.entrId) else null
            var followedLine: UsageLine? = null
            var followedSnapshot: UsageSnapshot? = null
            if (follow?.line != null) {
                try {
                    followedSnapshot = repository.fetchUsageForLine(follow.line)
                    followedLine = follow.line
                } catch (e: CancellationException) {
                    throw e
                } catch (e: AldotException.NeedLogin) {
                    throw e
                } catch (e: Exception) {
                    // 새 대표회선을 받지 못했으면 이번에는 보던 화면을 그대로 두고, 다음 새로고침에서 다시 따라간다
                    Log.w(TAG, "primary line follow failed", e)
                }
            }
            store.update { state ->
                // 회선 목록에서 사라졌고 위젯에도 지정되지 않은 회선의 예전 사용량은 지운다
                // (개인정보인 번호·요금제가 끝없이 쌓이지 않게)
                val keep = fetch.lines.mapNotNull { normalizeLineKey(it.entrId) }.toSet() +
                    state.widgetLines.values.mapNotNull(::normalizeLineKey) +
                    // 위젯에서 체크만 하고 다른 위젯에 표시하지 않은 회선도 계속 보관한다 (v1.3.0)
                    state.widgetRefreshLines.values.flatten().mapNotNull(::normalizeLineKey)
                // v1.3.2: 이번 응답에 통신사 이름이 비어 있어도 예전에 알아 둔 이름을 잃지 않게 채운다
                // (위젯 제목이 통신사 이름 대신 요금제 이름으로 바뀌는 것을 막는다)
                val lines = fetch.lines.map { it.keepingCarrierName(state.lineOf(it.entrId)) }
                // 따라갈 때는 새 대표회선이, 아니면 이번에 받은 회선이 화면에 남는다
                val shownKey = normalizeLineKey(followedLine?.entrId ?: fetch.entrId)
                val shownLine = lines.firstOrNull { normalizeLineKey(it.entrId) == shownKey }
                val snapshot = (followedSnapshot ?: fetch.snapshot)
                    .keepingPartnerName(state.previousSnapshotOf(shownKey))
                    .withPartnerName(shownLine?.carrierName)
                val primaryKey = normalizeLineKey(primaryLine(lines)?.entrId)
                state.copy(
                    snapshot = snapshot,
                    // 회선 목록과 지금 보고 있는 회선도 함께 저장한다 (다음 조회와 화면의 회선 선택에 쓴다)
                    lines = lines,
                    selectedEntrId = shownLine?.entrId ?: fetch.entrId,
                    // 새 대표회선을 받아 오지 못했으면 예전 키를 두고 다음 새로고침에서 다시 시도한다
                    lastPrimaryKey = when {
                        primaryKey == null -> state.lastPrimaryKey
                        follow?.changed == true && follow.line != null && followedLine == null -> state.lastPrimaryKey
                        else -> primaryKey
                    },
                    lineSnapshots = state.lineSnapshots.filterKeys { normalizeLineKey(it) in keep },
                    status = SyncStatus.OK,
                    errorMessage = null,
                    refreshingSince = null,
                    refreshingLines = emptySet(),
                )
            }
            if (followedLine != null) {
                refreshLog.append("primary follow ${normalizeLineKey(followedLine.entrId)}")
            }
            // v1.2.0: 홈 화면의 위젯마다 지정한 다른 회선들도 이어서 받아 회선별로 남긴다.
            // snapshot과 selectedEntrId는 방금 저장한, 사용자가 앱에서 고른 회선 값 그대로 둔다.
            // 위젯 회선 조회가 실패해도 앱 선택 회선은 이미 성공했으므로 조회 결과를 오류로 바꾸지 않는다
            try {
                syncWidgetLines(followedLine?.entrId ?: fetch.entrId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "widget lines sync failed", e)
            }
            SyncStatus.OK
        } catch (e: AldotException.NeedLogin) {
            // 토큰 만료: 마지막 값은 남겨 두고 상태만 바꾼다
            store.update {
                it.copy(status = SyncStatus.NEED_LOGIN, errorMessage = null, refreshingSince = null, refreshingLines = emptySet())
            }
            SyncStatus.NEED_LOGIN
        } catch (e: CancellationException) {
            // 화면이 사라지는 등 진짜 취소는 오류로 바꾸지 않고 그대로 알린다
            throw e
        } catch (e: IOException) {
            Log.w(TAG, "refresh failed", e)
            store.update {
                it.copy(
                    status = SyncStatus.ERROR,
                    errorMessage = ErrorText.of(e, online()),
                    refreshingSince = null,
                    refreshingLines = emptySet(),
                )
            }
            SyncStatus.ERROR
        }
        Log.i(TAG, "refresh: $status (background=$fromBackground, previous=$previous)")
        refreshLog.append("${if (fromBackground) "background" else "foreground"} $status")

        // 위젯 다시 그리기는 refreshLocked의 finally가 모든 경로에서 한다 (v1.2.1)
        when (status) {
            SyncStatus.OK -> {
                notifier.cancelNeedLogin()
                // 앱·위젯에서 조회에 성공하면 자동 갱신이 등록돼 있는지 확인한다.
                // 주기 작업 자신이 실행될 때는 건드리지 않는다.
                if (!fromBackground) scheduler.ensureScheduled()
            }
            SyncStatus.NEED_LOGIN -> onSessionLost(notify = shouldNotifyNeedLogin(previous, status, fromBackground))
            else -> Unit
        }
        return status
    }

    /**
     * 위젯에 지정된 다른 회선들의 사용량을 이어서 받아 lineSnapshots에 남긴다 (v1.2.0).
     * 회선을 하나도 지정하지 않았으면 아무것도 하지 않는다 (대부분의 사용자는 여기서 끝난다).
     *
     * 회선 하나가 받아질 때마다 위젯을 다시 그려 그 위젯이 바로 새 수치로 바뀐다.
     *
     * @param mainEntrId 방금 받은 앱 선택 회선. 이 회선은 이미 받았으므로 다시 묻지 않는다
     */
    private suspend fun syncWidgetLines(mainEntrId: String?) {
        val state = store.state.first()
        if (state.widgetLines.isEmpty()) return
        val pending = pendingEntrIds(state, mainEntrId ?: state.snapshotEntrId())
        if (pending.isEmpty()) return
        val refreshed = widgetLineSync.sync(
            state = state,
            mainEntrId = mainEntrId,
            fetch = { line -> repository.fetchUsageForLine(line) },
            onSnapshot = { entrId, snapshot ->
                // 회선 하나가 성공할 때마다 바로 저장한다: 뒤 회선에서 실패해도 이미 받은 값은 남는다
                // (이번 응답에 통신사 이름이 비어 있어도 예전에 알아 둔 이름은 지키다, v1.3.2)
                store.update { state ->
                    val kept = state.keepingPartnerName(entrId, snapshot)
                    state.copy(lineSnapshots = state.lineSnapshots + (entrId to kept))
                }
                // 그 위젯이 바로 새 수치로 바뀌게 한다 (다 받을 때까지 기다리지 않는다)
                updateWidgets()
            },
        )
        Log.i(TAG, "widget lines: $refreshed of ${pending.size} refreshed")
        if (refreshed > 0) refreshLog.append("widget lines +$refreshed")
    }

    /**
     * 위젯에서 체크한 회선들만 빠르게 다시 받는다 (v1.3.0).
     *
     * 위젯의 `↻`는 그 위젯에서 체크한 회선의 사용량만 새로 보여 주면 된다. 전체 갱신(회선 목록 API +
     * 앱 선택 회선 + 모든 위젯 회선)은 회선이 많을수록 느려서, 체크한 회선만 [UsageRepository.fetchUsageForLine]으로
     * 한 번씩 조회한다. 앱 화면에서 보던 회선이 대상에 있으면 그 값([UsageState.snapshot])도 함께 바꿔
     * 앱을 열었을 때 최신 값이 보이게 한다.
     *
     * 회선 목록을 아직 받지 못했으면(late login) 대상 회선을 찾을 수 없어 전체 갱신으로 넘긴다.
     * 한 회선이 실패해도 나머지는 계속 받고, 모두 실패했을 때만 오류로 표시한다.
     */
    private suspend fun refreshLines(fromBackground: Boolean, targetEntrIds: List<String>): SyncStatus = mutex.withLock {
        if (settings.demoMode()) return@withLock demoRefresh()
        val stored = store.state.first()
        // 회선 목록이 없으면 entrId로 회선을 찾을 수 없다: 목록까지 받는 전체 갱신으로
        if (stored.lines.isEmpty()) return@withLock refreshLocked(fromBackground)
        val targets = targetEntrIds
            .mapNotNull(::normalizeLineKey)
            .distinct()
            .mapNotNull { key -> stored.lines.firstOrNull { normalizeLineKey(it.entrId) == key } }
        // 계정에서 사라진 회선만 체크돼 있으면 받을 것이 없다: 그때도 전체 갱신으로 회선 목록을 새로 받는다
        if (targets.isEmpty()) return@withLock refreshLocked(fromBackground)

        val previous = stored.status
        val appKey = stored.snapshotEntrId()
        var refreshed = 0
        var lastFailure: Exception? = null
        try {
            extendSessionIfDue()
            for (line in targets) {
                val key = normalizeLineKey(line.entrId) ?: continue
                val snapshot = try {
                    repository.fetchUsageForLine(line)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: AldotException.NeedLogin) {
                    store.update {
                        it.copy(
                            status = SyncStatus.NEED_LOGIN,
                            errorMessage = null,
                            refreshingSince = null,
                            refreshingLines = emptySet(),
                        )
                    }
                    refreshLog.append("widget lines NEED_LOGIN")
                    updateWidgets()
                    onSessionLost(notify = shouldNotifyNeedLogin(previous, SyncStatus.NEED_LOGIN, fromBackground))
                    return@withLock SyncStatus.NEED_LOGIN
                } catch (e: Exception) {
                    // 한 회선의 오류는 그 회선만 건너뛴다 (나머지 체크한 회선은 계속 받는다)
                    Log.w(TAG, "widget line refresh failed: $key", e)
                    lastFailure = e
                    continue
                }
                store.update { state ->
                    // 이번 응답에 통신사 이름이 비어 있어도 예전에 알아 둔 이름을 지킨다 (v1.3.2)
                    val kept = state.keepingPartnerName(key, snapshot)
                    state.copy(
                        lineSnapshots = state.lineSnapshots + (key to kept),
                        // 앱에서 보고 있던 회선을 받았으면 앱 화면의 값도 같이 바꾼다
                        snapshot = if (key == appKey) kept else state.snapshot,
                        status = SyncStatus.OK,
                        errorMessage = null,
                    )
                }
                refreshed++
                // 회선 하나가 받아질 때마다 그 위젯이 바로 새 수치로 바뀐다
                updateWidgets()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: AldotException.NeedLogin) {
            // 로그인 연장 단계에서 만료를 알게 된 경우도 포함
            store.update {
                it.copy(status = SyncStatus.NEED_LOGIN, errorMessage = null, refreshingSince = null, refreshingLines = emptySet())
            }
            refreshLog.append("widget lines NEED_LOGIN")
            updateWidgets()
            onSessionLost(notify = shouldNotifyNeedLogin(previous, SyncStatus.NEED_LOGIN, fromBackground))
            return@withLock SyncStatus.NEED_LOGIN
        } catch (e: Exception) {
            Log.w(TAG, "widget line refresh failed", e)
            lastFailure = e
        }

        val status = if (refreshed > 0) {
            SyncStatus.OK
        } else {
            val message = ErrorText.of(
                lastFailure as? IOException ?: IOException(lastFailure?.message, lastFailure),
                online(),
            )
            store.update {
                it.copy(status = SyncStatus.ERROR, errorMessage = message, refreshingSince = null, refreshingLines = emptySet())
            }
            SyncStatus.ERROR
        }
        refreshLog.append("widget lines $refreshed/${targets.size} $status")
        if (status == SyncStatus.OK && !fromBackground) scheduler.ensureScheduled()
        status
    }

    /**
     * 위젯·앱의 새로고침 버튼. 3초에 한 번만 받는다(RefreshPolicy).
     * 받으면 "갱신 중"으로 표시해서 위젯과 앱 화면에 같이 보이게 한다.
     *
     * @param viaWorker true(위젯): 조회를 백그라운드 작업에 맡기다 (위젯 콜백은 오래 실행할 수 없다).
     *                  false(앱 화면): 여기서 바로 조회한다.
     * @return 요청을 받았는지 (3초 제한에 걸리면 false)
     */
    suspend fun requestRefresh(viaWorker: Boolean): Boolean {
        val now = System.currentTimeMillis()
        if (!RefreshPolicy.canRequest(store.state.first().lastRequestedAt, now)) return false
        if (!online()) {
            // 작업이 네트워크를 기다리는 동안 "갱신 중"이 계속 보이지 않도록 바로 실패로 표시한다
            store.update { it.copy(status = SyncStatus.ERROR, errorMessage = ErrorText.OFFLINE) }
            updateWidgets()
            return true
        }
        store.update { it.copy(refreshingSince = now, lastRequestedAt = now, refreshingLines = emptySet()) }
        updateWidgets()
        // 이미 도는 작업이 있으면 KEEP이 새 작업을 만들지 않고 그 작업에 합쳐진다.
        // 합쳐진 경우에도 그 작업이 끝날 때 표시를 지운다 (workerRefresh, v1.2.1)
        if (viaWorker) RefreshWorker.enqueueNow(context) else refresh()
        return true
    }

    /**
     * 홈 화면 위젯의 `↻` 버튼 (v1.3.0). 그 위젯에서 체크한 회선들만 받아 오는 작업을 건다.
     *
     * 체크한 회선이 없으면(예전 위젯) 그 위젯에 지정한 표시 회선 하나, 표시 회선도 없으면 전체를 받는다.
     * "갱신 중" 표시도 그 대상 회선에만 붙여, 다른 회선을 보여 주는 위젯은 그대로 둔다.
     *
     * @return 요청을 받았는지 (3초 제한에 걸리면 false)
     */
    suspend fun requestWidgetRefresh(appWidgetId: Int?): Boolean {
        val now = System.currentTimeMillis()
        val state = store.state.first()
        if (!RefreshPolicy.canRequest(state.lastRequestedAt, now)) return false
        val targets = state.refreshTargetsForWidget(appWidgetId)
        if (!online()) {
            store.update { it.copy(status = SyncStatus.ERROR, errorMessage = ErrorText.OFFLINE) }
            updateWidgets()
            return true
        }
        store.update {
            it.copy(
                refreshingSince = now,
                lastRequestedAt = now,
                // 비어 있으면 "전체"라는 뜻이다 (isWidgetRefreshing)
                refreshingLines = targets.orEmpty(),
            )
        }
        updateWidgets()
        // 이미 도는 작업이 있으면 APPEND_OR_REPLACE로 그 뒤에 붙여, 이번에 체크한 회선을 반드시 받게 한다
        // (KEEP은 돌고 있는 작업에 합쳐져 새 대상 회선을 놓진다)
        enqueueRefresh(targets)
        return true
    }

    /** 알람 처리가 제한 시간을 넘겼을 때. 취소되면 아래 기록이 남지 않으므로 따로 남긴다. */
    suspend fun recordAlarmTimeout() = refreshLog.append("alarm TIMEOUT")

    /** 안전망 알람이 울렸을 때: 사용량은 조회하지 않고 로그인만 연장한다 (요청 1개). */
    suspend fun keepSessionAlive(): Unit = mutex.withLock {
        if (settings.demoMode()) return@withLock
        // 절전 중에 통신이 막혀 있는지 기록해 둔다 (BLOCKED면 알람은 울렸지만 네트워크를 못 쓰는 상태).
        // 이 BLOCKED 상태는 옛 NetworkInfo로만 알 수 있어서, 사라질 예정인 API인 걸 알고 쓴다.
        @Suppress("DEPRECATION")
        val network = context.getSystemService(ConnectivityManager::class.java).activeNetworkInfo?.detailedState
        refreshLog.append("alarm fired net=$network")
        val previous = store.state.first().status
        if (previous == SyncStatus.NEED_LOGIN) {
            keepAlive.cancel()
            return@withLock
        }
        try {
            repository.extendSession()
            onSessionExtended()
            refreshLog.append("alarm extend OK")
        } catch (e: AldotException.NeedLogin) {
            refreshLog.append("alarm NEED_LOGIN")
            store.update { it.copy(status = SyncStatus.NEED_LOGIN, errorMessage = null) }
            updateWidgets()
            onSessionLost(notify = true)
        } catch (e: IOException) {
            refreshLog.append("alarm ERROR ${e.javaClass.simpleName}")
            val now = System.currentTimeMillis()
            if (SessionPolicy.shouldRetryAlarm(settings.sessionExtendedAt(), now)) {
                keepAlive.arm(SessionPolicy.ALARM_RETRY_MILLIS)
            }
        }
    }

    /** 앱 프로세스가 뜰 때 알람을 다시 맞춘다. 재부팅하면 알람이 사라지기 때문이다. */
    suspend fun ensureKeepAliveArmed() {
        val extendedAt = settings.sessionExtendedAt()
        if (extendedAt == 0L || store.state.first().status == SyncStatus.NEED_LOGIN) return
        val dueIn = extendedAt + SessionPolicy.nextAlarmDelayMillis() - System.currentTimeMillis()
        keepAlive.arm(dueIn.coerceAtLeast(MIN_ALARM_DELAY_MILLIS))
    }

    /** 로그아웃: 개인정보인 마지막 사용량도 지우고 "로그인 필요" 상태로 둔다. */
    suspend fun markLoggedOut() {
        notifier.cancelNeedLogin()
        store.update { UsageState(status = SyncStatus.NEED_LOGIN) }
        updateWidgets()
        onSessionLost(notify = false)
    }

    /** 마지막 연장 후 시간이 지났으면 조회 전에 먼저 연장한다. 네트워크 오류는 뒤이은 조회 결과에 맡긴다. */
    private suspend fun extendSessionIfDue() {
        if (!SessionPolicy.shouldExtend(settings.sessionExtendedAt(), System.currentTimeMillis())) return
        try {
            repository.extendSession()
            onSessionExtended()
            refreshLog.append("extend OK")
        } catch (e: AldotException.NeedLogin) {
            throw e
        } catch (e: IOException) {
            Log.w(TAG, "extend failed: ${e.message}")
            refreshLog.append("extend ERROR ${e.javaClass.simpleName}")
        }
    }

    private suspend fun onSessionExtended() {
        settings.setSessionExtendedAt(System.currentTimeMillis())
        keepAlive.arm(SessionPolicy.nextAlarmDelayMillis())
    }

    private suspend fun onSessionLost(notify: Boolean) {
        settings.setSessionExtendedAt(0)
        keepAlive.cancel()
        if (notify) notifier.notifyNeedLogin()
        // 반드시 마지막에: 주기 작업 안에서 불렸다면 자기 자신이 취소되어 이후 코드가 중단된다
        scheduler.cancel()
    }

    /**
     * 샘플 데이터 모드의 새로고침: 서버에 묻지 않고 잠깐 기다린 뒤 가짜 데이터의 시각만 새로 바꾼다.
     * 위젯에 지정된 회선들에도 샘플 사용량을 채워, 시험용 모드에서도 위젯마다 다른 회선이 보이게 한다.
     */
    private suspend fun demoRefresh(): SyncStatus {
        delay(DEMO_REFRESH_MILLIS)
        store.update { state ->
            val sample = sampleSnapshot()
            val extra = pendingEntrIds(state, state.selectedEntrId).associateWith { entrId ->
                val line = state.lines.firstOrNull { normalizeLineKey(it.entrId) == entrId }
                sample.copy(
                    phoneMasked = line?.phoneMasked ?: sample.phoneMasked,
                    partnerName = line?.carrierName ?: sample.partnerName,
                    planName = line?.planName ?: sample.planName,
                )
            }
            state.copy(
                snapshot = sample,
                lineSnapshots = state.lineSnapshots + extra,
                status = SyncStatus.OK,
                errorMessage = null,
                refreshingSince = null,
                refreshingLines = emptySet(),
            )
        }
        refreshLog.append("demo OK")
        updateWidgets()
        return SyncStatus.OK
    }

    /** 테마 색처럼 사용량이 아닌 것이 바뀌었을 때도 홈 화면의 위젯을 다시 그린다. */
    suspend fun redrawWidgets() = updateWidgets()

    private suspend fun updateWidgets() {
        runCatching { widgetUpdater() }
            .onFailure { Log.w(TAG, "widget update failed", it) }
    }

    private companion object {
        const val TAG = "AldotSync"
        const val MIN_ALARM_DELAY_MILLIS = 60_000L
        const val DEMO_REFRESH_MILLIS = 1_200L

        /** 지금 인터넷에 연결돼 있는지 (기본값. 시험에서는 [online]으로 바꿔 끼운다) */
        fun isOnline(context: Context): Boolean {
            val manager = context.getSystemService(ConnectivityManager::class.java)
            val capabilities = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
            return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }
    }
}
