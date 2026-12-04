package com.twincheck;

import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import picocli.CommandLine;

/** Spring Boot provides constructor injection; Picocli provides the CLI surface. */
// The CLI uses JDBC directly against Testcontainers; no application DataSource is needed.
@SpringBootApplication(exclude = DataSourceAutoConfiguration.class)
public class TwinCheckApplication {

    public static void main(String[] args) {
        SpringApplication application = new SpringApplication(TwinCheckApplication.class);
        application.setBannerMode(Banner.Mode.OFF);
        ConfigurableApplicationContext context = application.run(args);
        CommandLine root = new CommandLine(context.getBean(TwinCheckCommand.class));
        root.addSubcommand(new CommandLine(context.getBean(RunCommand.class)));
        root.addSubcommand(new CommandLine(context.getBean(BundleCommand.class)));
        root.addSubcommand(new CommandLine(context.getBean(ContractDiffCommand.class)));
        root.addSubcommand(new CommandLine(context.getBean(GenerateScenariosCommand.class)));
        int exitCode = root.execute(args);
        context.close();
        System.exit(exitCode);
    }
}
