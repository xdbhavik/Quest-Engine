package com.questengine.blueprint;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

/** Where the editor last drew a node. Only a hint for layout. */
public record Position(
        @NotNull @DecimalMin("-1000000") @DecimalMax("1000000") Double x,
        @NotNull @DecimalMin("-1000000") @DecimalMax("1000000") Double y) {
}
