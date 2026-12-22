package se.fk.rimfrost.modellverktyg;

import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProject;

import java.io.File;
import java.util.List;

/** Genererar enbart modellklasser; livscykel och datahantering finns i PoC-kärnan. */
@Mojo(name = "generate", defaultPhase = LifecyclePhase.GENERATE_SOURCES, threadSafe = true)
public final class GenerateMojo extends AbstractMojo {
    @Parameter(required = true)
    private File schema;
    @Parameter(required = true)
    private File profile;
    @Parameter(defaultValue = "${project.build.directory}/generated-sources/ffa", required = true)
    private File outputDirectory;
    @Parameter(defaultValue = "${project}", readonly = true, required = true)
    private MavenProject project;

    @Override
    public void execute() throws MojoExecutionException {
        try {
            var model = new SdlFrontend().read(List.of(schema.toPath()));
            var generator = new JavaGenerator(model, JavaProfile.read(profile.toPath()), JavaGenerator.defaultTemplates());
            generator.generate(outputDirectory.toPath());
            project.addCompileSourceRoot(outputDirectory.getAbsolutePath());
            getLog().info("Generated SDL model in " + outputDirectory);
        } catch (Exception e) {
            throw new MojoExecutionException("Model generation failed: " + e.getMessage(), e);
        }
    }
}
