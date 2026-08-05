package com.apistation.risk.internal.application;

import com.apistation.auth.api.OperationAuditCommand;
import com.apistation.auth.api.OperationAuditWriter;
import com.apistation.common.api.error.BusinessException;
import com.apistation.risk.api.RiskErrorCode;
import com.apistation.risk.api.RiskEventStatus;
import com.apistation.risk.internal.domain.RiskEvent;
import com.apistation.risk.internal.domain.RiskEventRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class RiskEventManagementService {

    public static final String EVENT_HANDLE = "RISK_EVENT_HANDLE";
    public static final String EVENT_IGNORE = "RISK_EVENT_IGNORE";

    private final RiskEventRepository eventRepository;
    private final OperationAuditWriter operationAuditWriter;

    public RiskEventManagementService(
            RiskEventRepository eventRepository,
            OperationAuditWriter operationAuditWriter) {
        this.eventRepository = eventRepository;
        this.operationAuditWriter = operationAuditWriter;
    }

    @Transactional
    public RiskEventItem changeStatus(ChangeRiskEventStatusCommand command) {
        String operation = operation(command.targetStatus());
        requireCommand(command);
        RiskEvent event = eventRepository.findByEventNoForUpdate(command.eventNo()).orElse(null);
        if (event == null) {
            auditFailure(operation, command, null, RiskErrorCode.EVENT_NOT_FOUND);
            throw new BusinessException(RiskErrorCode.EVENT_NOT_FOUND);
        }
        RiskEventStatus previous = event.status();
        try {
            event.resolve(command.targetStatus(), command.operatorId(), command.remark(), LocalDateTime.now());
            eventRepository.save(event);
        } catch (IllegalStateException | IllegalArgumentException exception) {
            auditFailure(operation, command, previous, RiskErrorCode.INVALID_EVENT_TRANSITION);
            throw new BusinessException(RiskErrorCode.INVALID_EVENT_TRANSITION);
        }
        Map<String, String> details = new LinkedHashMap<>();
        details.put("eventNo", event.eventNo());
        details.put("previousStatus", previous.name());
        details.put("currentStatus", event.status().name());
        details.put("remark", command.remark());
        operationAuditWriter.recordSuccess(auditCommand(operation, command, details));
        return RiskEventItem.from(event);
    }

    private void auditFailure(
            String operation,
            ChangeRiskEventStatusCommand command,
            RiskEventStatus previous,
            RiskErrorCode errorCode) {
        Map<String, String> details = new LinkedHashMap<>();
        details.put("eventNo", command.eventNo());
        if (previous != null) {
            details.put("previousStatus", previous.name());
        }
        if (command.targetStatus() != null) {
            details.put("requestedStatus", command.targetStatus().name());
        }
        details.put("remark", command.remark());
        details.put("errorCode", errorCode.code());
        operationAuditWriter.recordFailureSafely(auditCommand(operation, command, details));
    }

    private static OperationAuditCommand auditCommand(
            String operation,
            ChangeRiskEventStatusCommand command,
            Map<String, String> details) {
        return new OperationAuditCommand(
                command.operatorId(), "ADMIN", "RISK", operation, "RISK_EVENT",
                command.eventNo(), details, command.clientIp(), command.traceId());
    }

    private static String operation(RiskEventStatus target) {
        if (target == RiskEventStatus.HANDLED) {
            return EVENT_HANDLE;
        }
        if (target == RiskEventStatus.IGNORED) {
            return EVENT_IGNORE;
        }
        throw new BusinessException(RiskErrorCode.INVALID_EVENT_TRANSITION);
    }

    private static void requireCommand(ChangeRiskEventStatusCommand command) {
        if (command == null || command.eventNo() == null
                || !command.eventNo().matches("RE[A-F0-9]{32}")
                || command.operatorId() == null || command.operatorId() <= 0
                || command.remark() == null || command.remark().isBlank()
                || command.remark().strip().length() > 512) {
            throw new BusinessException(RiskErrorCode.INVALID_EVENT_TRANSITION);
        }
    }
}
