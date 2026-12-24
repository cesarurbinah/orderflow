package io.github.cesarurbinah.orderflow.notifications;

import jakarta.validation.constraints.NotNull;

public record EmailSetting(@NotNull Boolean emailEnabled) {
}
