package org.flowdigger.gradle.ooxml;

import org.flowdigger.gradle.ooxml.recognizer.AssetRecognizer;
import org.flowdigger.gradle.ooxml.recognizer.RecognizerRegistry;
import org.flowdigger.xir.XirSerializer;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;

import javax.inject.Inject;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Converts OOXML inputs into canonical XML documents.
 */
@DisableCachingByDefault(because = "Output fan-out depends on input collection shape")
public abstract class OoXmlToCanonicalTask extends DefaultTask {

    @Inject
    public OoXmlToCanonicalTask() {
        getLegacyXmlOutput().convention(false);
        getTargetExtension().convention(".xml1");
        getRecognizerClassNames().convention(List.of());
    }

    @Optional
    @InputFile
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract RegularFileProperty getInputFile();

    @Optional
    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract ConfigurableFileCollection getSourceFiles();

    @OutputDirectory
    public abstract DirectoryProperty getOutputDirectory();

    @Input
    public abstract Property<Boolean> getLegacyXmlOutput();

    @Input
    public abstract Property<String> getTargetExtension();

    @Input
    @Optional
    public abstract Property<String> getOutputFormat();

    @Input
    public abstract ListProperty<String> getRecognizerClassNames();

    /**
     * Adds one or more sources using Gradle file notation.
     *
     * @param source file, folder, fileTree, or collection.
     */
    public void source(Object source) {
        getSourceFiles().from(source);
    }

    /**
     * Runs canonicalization for all resolved OOXML sources.
     */
    @TaskAction
    public void convert() {
        OpenXmlValidator validator = new OpenXmlValidator();
        CanonicalXmlSerializer serializer = new CanonicalXmlSerializer();
        CanonicalXirSerializer xirSerializer = new CanonicalXirSerializer();
        CanonicalZipPackageWriter packageWriter = new CanonicalZipPackageWriter();
        Path outputRoot = getOutputDirectory().get().getAsFile().toPath();
        Set<File> inputs = InputCollector.resolve(getInputFile(), getSourceFiles());
        OoXmlCanonicalizer canonicalizer = new OoXmlCanonicalizer(buildRegistry());
        String targetExtension = normalizedTargetExtension();
        XirSerializer.OutputFormat outputFormat = resolveOutputFormat(targetExtension);
        try {
            Files.createDirectories(outputRoot);
            getLogger().debug("Preparing OOXML to canonical conversion for {} input file(s)", inputs.size());
            for (File input : inputs) {
                validator.validate(input);
                Path output = outputRoot.resolve(toOutputName(input, targetExtension));
                getLogger().debug("Converting '{}' to '{}'", input.getAbsolutePath(), output.toAbsolutePath());
                var canonical = canonicalizer.canonicalize(input);
                if (getLegacyXmlOutput().getOrElse(false)) {
                    if (isXirTarget(targetExtension)) {
                        xirSerializer.write(canonical, output, outputFormat);
                    } else {
                        serializer.write(canonical, output);
                    }
                } else {
                    packageWriter.write(canonical, input, output, targetExtension, outputFormat);
                }
            }
        } catch (Exception e) {
            throw new GradleException("Failed to convert OOXML to canonical XML", e);
        }
    }

    private XirSerializer.OutputFormat resolveOutputFormat(String targetExtension) {
        String format = getOutputFormat().getOrNull();
        if (format == null) {
            return XirSerializer.OutputFormat.BEAUTIFIED;
        }
        if ("compact".equalsIgnoreCase(format.trim())) {
            return XirSerializer.OutputFormat.COMPACT;
        }
        if ("beautified".equalsIgnoreCase(format.trim())) {
            if (isXirTarget(targetExtension)) {
                getLogger().warn("{}: using compact XIR; OOXML canonical content can contain significant whitespace.", getPath());
            }
            return XirSerializer.OutputFormat.COMPACT;
        }
        throw new GradleException("outputFormat must be 'compact' or 'beautified', got: " + format);
    }

    private RecognizerRegistry buildRegistry() {
        List<AssetRecognizer> additional = new ArrayList<>();
        for (String className : getRecognizerClassNames().getOrElse(List.of())) {
            additional.add(instantiateRecognizer(className));
        }
        return RecognizerRegistry.defaultRegistry(additional);
    }

    private AssetRecognizer instantiateRecognizer(String className) {
        try {
            Class<?> type = Class.forName(className);
            if (!AssetRecognizer.class.isAssignableFrom(type)) {
                throw new GradleException("Configured recognizer does not implement AssetRecognizer: " + className);
            }
            return (AssetRecognizer) type.getDeclaredConstructor().newInstance();
        } catch (GradleException e) {
            throw e;
        } catch (Exception e) {
            throw new GradleException("Failed to instantiate recognizer: " + className, e);
        }
    }

    private String toOutputName(File input, String targetExtension) throws IOException {
        String name = input.getName();
        int dot = name.lastIndexOf('.');
        String stem = dot > 0 ? name.substring(0, dot) : name;
        if (getLegacyXmlOutput().getOrElse(false)) {
            return stem + targetExtension;
        }
        String extension = dot > 0 ? name.substring(dot + 1).toLowerCase() : "ooxml";
        return stem + "_" + extension + ".zip";
    }

    private String normalizedTargetExtension() {
        String configured = getTargetExtension().getOrElse(".xml1").trim();
        if (configured.isBlank()) {
            throw new GradleException("targetExtension must not be blank");
        }
        return configured.startsWith(".") ? configured : "." + configured;
    }

    private boolean isXirTarget(String targetExtension) {
        return ".xir".equalsIgnoreCase(targetExtension);
    }
}
