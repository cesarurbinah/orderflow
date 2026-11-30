package io.github.cesarurbinah.orderflow.catalog;

import java.util.Arrays;

import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class CatalogServiceApplication {

	public static void main(String[] args) {
		SpringApplication.run(CatalogServiceApplication.class, args);
	}

	/* @Bean 
	ApplicationRunner listAllBeans(ApplicationContext ctx) {
		return args -> Arrays.stream(ctx.getBeanDefinitionNames())
				.sorted()
				.forEach(System.out::println);
	} */

	@Bean 
	ApplicationRunner listBeansWithFilter(ApplicationContext ctx) {
		return args -> Arrays.stream(ctx.getBeanDefinitionNames())
				.filter(n -> ctx.getType(n) != null
						&& ctx.getType(n).getName()
								.startsWith("io.github.cesarurbinah"))
				.forEach(System.out::println);
	}

}
