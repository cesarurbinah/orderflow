package io.github.cesarurbinah.orderflow.common;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Activa las tareas programadas y en segundo plano de todos los módulos. */
@Configuration
@EnableScheduling
@EnableAsync
class SchedulingConfig {
}
