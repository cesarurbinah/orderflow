package io.github.cesarurbinah.orderflow.catalog.katas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

class ContainerKataTest {
    
    interface Greeter { String greet(); }

    @Component @Primary
    static class FormalGreeter implements Greeter {
        public String greet() {
            return "Good morning";
        }
    }

    @Component 
    static class CasualGreeter implements Greeter {
        public String greet() {
            return "Hello!";
        }
    }

    @Component @Scope("prototype")
    static class Counter { }

    @Configuration
    @ComponentScan(basePackageClasses = ContainerKataTest.class)
    static class TestConfig { }

    @Test
    void singletonVsPrototype() {
        try (var ctx = new AnnotationConfigApplicationContext(TestConfig.class)) {
            // Singleton
            Greeter firstGreeter = ctx.getBean(Greeter.class);
            Greeter secondGreeter = ctx.getBean(Greeter.class);

            assertSame(firstGreeter, secondGreeter);
            assertInstanceOf(FormalGreeter.class, firstGreeter);
            assertEquals("Good morning", firstGreeter.greet());
            assertEquals("Good morning", secondGreeter.greet());

            // Prototype
            Counter firstCounter = ctx.getBean(Counter.class);
            Counter secondCounter = ctx.getBean(Counter.class);

            assertNotSame(firstCounter, secondCounter);
        }
    }
}
