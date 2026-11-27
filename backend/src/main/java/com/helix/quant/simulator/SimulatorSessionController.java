package com.helix.quant.simulator;

import com.helix.quant.auth.AuthPrincipal;
import com.helix.quant.auth.AuthenticationFailureException;
import com.helix.quant.entitlement.PermissionChecker;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.Map;

/**
 * 模拟会话 API：会话生命周期（创建/启动/暂停/停止）、单日推进、catch-up 及各类查询。
 *
 * <p>所有接口要求已登录；写操作需 {@code SIMULATOR_WRITE} 权限，读操作需 {@code SIMULATOR_READ} 权限。
 * 资源归属由 service 层按 ownerId 校验。</p>
 */
@RestController
@RequestMapping("/api/v1/simulator/sessions")
public class SimulatorSessionController {
    private final SimulatorSessionService sessions;
    private final SimulatorAdvanceService advances;
    private final SimulatorQueryService queries;
    private final PermissionChecker permissions;
    private final SimulatorCatchUpJobService catchUpJobs;
    private final SimulatorTimelineService timeline;

    /** Spring 构造注入入口；另有 5 参兼容构造器，多构造器时必须显式标注注入点。 */
    @Autowired
    public SimulatorSessionController(SimulatorSessionService sessions,
                                      SimulatorAdvanceService advances,
                                      SimulatorQueryService queries,
                                      PermissionChecker permissions,
                                      SimulatorCatchUpJobService catchUpJobs,
                                      SimulatorTimelineService timeline) {
        this.sessions = sessions;
        this.advances = advances;
        this.queries = queries;
        this.permissions = permissions;
        this.catchUpJobs = catchUpJobs;
        this.timeline = timeline;
    }

    /**
     * 兼容构造器：没有时间轴服务时按 5 参构造。
     *
     * <p>时间轴是只读增强，缺少它不应让整个模拟交易接口不可用；此时时间轴接口会明确返回
     * 「日历不可用」，而不是给出错误的小球。</p>
     */
    public SimulatorSessionController(SimulatorSessionService sessions,
                                      SimulatorAdvanceService advances,
                                      SimulatorQueryService queries,
                                      PermissionChecker permissions,
                                      SimulatorCatchUpJobService catchUpJobs) {
        this(sessions, advances, queries, permissions, catchUpJobs, null);
    }

    /** 基于当前用户的一条成功回测创建模拟会话，返回 CREATED 状态会话。 */
    @PostMapping
    public ResponseEntity<SimulatorSessionResponse> create(Authentication authentication,
                                                           @RequestBody CreateSimulatorSessionRequest request) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_WRITE");
        return ResponseEntity.status(HttpStatus.CREATED).body(sessions.create(principal.userId(), request));
    }

    /** 列出当前用户的模拟会话。 */
    @GetMapping
    public SimulatorSessionList list(Authentication authentication) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_READ");
        return sessions.list(principal.userId());
    }

    /** 查询单个会话详情。 */
    @GetMapping("/{sessionId}")
    public SimulatorSessionResponse get(Authentication authentication, @PathVariable String sessionId) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_READ");
        return sessions.get(principal.userId(), sessionId);
    }

    /** 启动会话（CREATED/PAUSED → RUNNING）。 */
    @PostMapping("/{sessionId}/start")
    public SimulatorSessionResponse start(Authentication authentication, @PathVariable String sessionId) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_WRITE");
        return sessions.start(principal.userId(), sessionId);
    }

    /** 暂停会话（RUNNING → PAUSED）。 */
    @PostMapping("/{sessionId}/pause")
    public SimulatorSessionResponse pause(Authentication authentication, @PathVariable String sessionId) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_WRITE");
        return sessions.pause(principal.userId(), sessionId);
    }

    /** 停止会话（→ STOPPED）；{@code liquidate=true} 当前不支持（M3），由 service 拒绝。 */
    @PostMapping("/{sessionId}/stop")
    public SimulatorSessionResponse stop(Authentication authentication,
                                         @PathVariable String sessionId,
                                         @RequestParam(defaultValue = "false") boolean liquidate) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_WRITE");
        return sessions.stop(principal.userId(), sessionId, liquidate);
    }

    /** 删除会话及其历史；未停止的会话会先停止并结算，把资金回收进资金池。返回 204。 */
    @DeleteMapping("/{sessionId}")
    public ResponseEntity<Void> delete(Authentication authentication, @PathVariable String sessionId) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_WRITE");
        sessions.delete(principal.userId(), sessionId);
        return ResponseEntity.noContent().build();
    }

    /** 提交单日推进；请求体可省略，tradeDate 为空时由服务端推导下一交易日。返回 202。 */
    @PostMapping("/{sessionId}/advances")
    public ResponseEntity<SimulatorAdvanceResponse> advance(Authentication authentication,
                                                            @PathVariable String sessionId,
                                                            @RequestBody(required = false) CreateSimulatorAdvanceRequest request) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_WRITE");
        return ResponseEntity.accepted().body(advances.requestAdvance(principal.userId(), sessionId,
                request == null ? new CreateSimulatorAdvanceRequest(null) : request));
    }

    /** 分页查询会话的推进记录。 */
    @GetMapping("/{sessionId}/advances")
    public SimulatorAdvanceList advances(Authentication authentication,
                                         @PathVariable String sessionId,
                                         @RequestParam(defaultValue = "1") int page,
                                         @RequestParam(defaultValue = "50") int pageSize) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_READ");
        return queries.listAdvances(principal.userId(), sessionId, page, pageSize);
    }

    /** 同步 catch-up：阻塞推进多日直到完成、失败或到达上限（maxDays）。返回 202。 */
    @PostMapping("/{sessionId}/advances:catchUp")
    public ResponseEntity<SimulatorCatchUpResponse> catchUp(Authentication authentication,
                                                            @PathVariable String sessionId,
                                                            @RequestParam(required = false) Integer maxDays) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_WRITE");
        return ResponseEntity.accepted().body(advances.catchUp(principal.userId(), sessionId, maxDays));
    }

    /** 创建异步 catch-up 任务，立即返回任务 ID，由后台调度器逐日推进。返回 202。 */
    @PostMapping("/{sessionId}/catch-up-jobs")
    public ResponseEntity<SimulatorCatchUpJobCreateResponse> createCatchUpJob(
            Authentication authentication,
            @PathVariable String sessionId,
            @RequestParam(required = false) Integer maxDays) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_WRITE");
        return ResponseEntity.accepted().body(catchUpJobs.create(principal.userId(), sessionId, maxDays));
    }

    /** 查询 catch-up 任务状态。 */
    @GetMapping("/{sessionId}/catch-up-jobs/{jobId}")
    public SimulatorCatchUpJobResponse getCatchUpJob(Authentication authentication,
                                                     @PathVariable String sessionId,
                                                     @PathVariable String jobId) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_READ");
        return catchUpJobs.get(principal.userId(), sessionId, jobId);
    }

    /** 查询单条推进记录。 */
    @GetMapping("/{sessionId}/advances/{advanceId}")
    public SimulatorAdvanceResponse getAdvance(Authentication authentication,
                                               @PathVariable String sessionId,
                                               @PathVariable String advanceId) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_READ");
        return advances.getAdvance(principal.userId(), sessionId, advanceId);
    }

    /** 查询持仓；{@code date} 为空时取最近一个有快照的交易日。 */
    @GetMapping("/{sessionId}/positions")
    public Map<String, Object> positions(Authentication authentication,
                                         @PathVariable String sessionId,
                                         @RequestParam(required = false) LocalDate date) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_READ");
        return queries.positions(principal.userId(), sessionId, date);
    }

    /** 查询成交明细；{@code tradeDate} 为空时跨日返回。 */
    @GetMapping("/{sessionId}/trades")
    public Map<String, Object> trades(Authentication authentication,
                                      @PathVariable String sessionId,
                                      @RequestParam(required = false) LocalDate tradeDate,
                                      @RequestParam(defaultValue = "50") int pageSize) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_READ");
        return queries.trades(principal.userId(), sessionId, tradeDate, pageSize);
    }

    /** 查询净值曲线。 */
    @GetMapping("/{sessionId}/equity-curve")
    public Map<String, Object> equityCurve(Authentication authentication, @PathVariable String sessionId) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_READ");
        return queries.equityCurve(principal.userId(), sessionId);
    }

    /** 查询风险事件。 */
    @GetMapping("/{sessionId}/risk-events")
    public Map<String, Object> riskEvents(Authentication authentication, @PathVariable String sessionId) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_READ");
        return queries.riskEvents(principal.userId(), sessionId);
    }

    /**
     * 查询会话的交易日时间轴。
     *
     * <p>给前端渲染交易日轴用：逐日给出「是否交易日 / 推进到没有 / 当日买卖笔数 / 当日权益与收益率」。
     * {@code from}/{@code to} 缺省时以会话已推进日为锚点给出默认窗口。</p>
     */
    @GetMapping("/{sessionId}/timeline")
    public SimulatorTradingCalendarResponse timeline(Authentication authentication,
                                                      @PathVariable String sessionId,
                                                      @RequestParam(required = false) LocalDate from,
                                                      @RequestParam(required = false) LocalDate to) {
        AuthPrincipal principal = requirePrincipal(authentication);
        permissions.requirePermission(principal.userId(), "SIMULATOR_READ");
        return timeline.timeline(principal.userId(), sessionId, from, to);
    }

    private static AuthPrincipal requirePrincipal(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthPrincipal principal)) {
            throw new AuthenticationFailureException("请先登录后继续");
        }
        return principal;
    }
}
