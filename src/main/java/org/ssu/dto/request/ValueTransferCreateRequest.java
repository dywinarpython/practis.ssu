package org.ssu.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(name = "ValueTransferCreateRequest", description = "Payload to create a value transfer")
public class ValueTransferCreateRequest {

    @NotNull
    @Schema(description = "Sender responsible person id", example = "1", requiredMode = Schema.RequiredMode.REQUIRED)
    private Integer fromResponsiblePersonId;

    @NotNull
    @Schema(description = "Recipient responsible person id", example = "2", requiredMode = Schema.RequiredMode.REQUIRED)
    private Integer toResponsiblePersonId;

    @NotNull
    @Schema(description = "Material value id", example = "1", requiredMode = Schema.RequiredMode.REQUIRED)
    private Integer materialValueId;

    @Schema(description = "Transfer date and time (defaults to the current time)", example = "2026-09-23T17:00:00")
    private LocalDateTime date;

    @AssertTrue(message = "fromResponsiblePersonId and toResponsiblePersonId must not be the same")
    @Schema(hidden = true)
    public boolean isFromAndToDifferent() {
        return fromResponsiblePersonId == null || !fromResponsiblePersonId.equals(toResponsiblePersonId);
    }
}
