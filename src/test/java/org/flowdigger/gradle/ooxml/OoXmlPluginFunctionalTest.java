package org.flowdigger.gradle.ooxml;

import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.GradleRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OoXmlPluginFunctionalTest {
    @TempDir
    Path tempDir;

    @Test
    void runsTaskInConsumerBuild() throws Exception {
        Path projectDir = tempDir.resolve("consumer");
        Files.createDirectories(projectDir.resolve("docs"));
        copyFixture(projectDir.resolve("docs"), "v1-benchmark.docx", "v1-benchmark.docx");

        Files.writeString(projectDir.resolve("settings.gradle"), "rootProject.name = 'ooxml-functional-test'\n", StandardCharsets.UTF_8);
        Files.writeString(projectDir.resolve("build.gradle"), """
                plugins {
                    id 'org.flowdigger.ooxml'
                }

                tasks.named('ooxmlToCanonical', org.flowdigger.gradle.ooxml.OoXmlToCanonicalTask) {
                    source(fileTree(layout.projectDirectory.dir('docs')) {
                        include '**/*.docx'
                    })
                }
                """, StandardCharsets.UTF_8);

        BuildResult result = GradleRunner.create()
                .withProjectDir(projectDir.toFile())
                .withArguments("ooxmlToCanonical")
                .withPluginClasspath()
                .build();

        assertTrue(result.getOutput().contains("BUILD SUCCESSFUL"));
        assertTrue(Files.exists(projectDir.resolve("build/ooxml/canonical/v1-benchmark_docx.zip")));
        assertTrue(zipEntryExists(projectDir.resolve("build/ooxml/canonical/v1-benchmark_docx.zip"), "canonical.xml1"));
    }

    @Test
    void convertsAndValidatesAllFormatsEndToEnd() throws Exception {
        Path projectDir = tempDir.resolve("consumer-e2e");
        Files.createDirectories(projectDir.resolve("docs"));
        copyFixture(projectDir.resolve("docs"), "v1-benchmark.docx", "v1-benchmark.docx");
        copyFixture(projectDir.resolve("docs"), "v1-benchmark.pptx", "slides.pptx");
        copyFixture(projectDir.resolve("docs"), "v1-benchmark.xlsx", "register.xlsx");

        Files.writeString(projectDir.resolve("settings.gradle"), "rootProject.name = 'ooxml-functional-e2e'\n", StandardCharsets.UTF_8);
        Files.writeString(projectDir.resolve("build.gradle"), """
                plugins {
                    id 'org.flowdigger.ooxml'
                }

                tasks.named('ooxmlToCanonical', org.flowdigger.gradle.ooxml.OoXmlToCanonicalTask) {
                    source(fileTree(layout.projectDirectory.dir('docs')) {
                        include '**/*.docx', '**/*.pptx', '**/*.xlsx'
                    })
                }

                tasks.named('validateCanonical', org.flowdigger.gradle.ooxml.ValidateCanonicalTask) {
                    inputDirectory.set(layout.buildDirectory.dir('ooxml/canonical'))
                    dependsOn(tasks.named('ooxmlToCanonical'))
                }
                """, StandardCharsets.UTF_8);

        BuildResult result = GradleRunner.create()
                .withProjectDir(projectDir.toFile())
                .withArguments("ooxmlToCanonical", "validateCanonical")
                .withPluginClasspath()
                .build();

        assertTrue(result.getOutput().contains("BUILD SUCCESSFUL"));
        assertTrue(Files.exists(projectDir.resolve("build/ooxml/canonical/v1-benchmark_docx.zip")));
        assertTrue(Files.exists(projectDir.resolve("build/ooxml/canonical/slides_pptx.zip")));
        assertTrue(Files.exists(projectDir.resolve("build/ooxml/canonical/register_xlsx.zip")));
    }

    @Test
    void bootstrapsSchematronWithXmlPluginFromOoXmlExtension() throws Exception {
        Path projectDir = tempDir.resolve("consumer-schematron");
        Files.createDirectories(projectDir.resolve("src/main/xml"));

        File ooxmlPluginDir = new File(System.getProperty("user.dir"));
        File xmlPluginDir = new File(ooxmlPluginDir.getParentFile(), "gradle-xml-plugin");

        Files.writeString(projectDir.resolve("settings.gradle"), """
                pluginManagement {
                    includeBuild('%s')
                }
                rootProject.name = 'ooxml-schematron-e2e'
                """.formatted(xmlPluginDir.getAbsolutePath().replace('\\', '/')), StandardCharsets.UTF_8);

        Files.writeString(projectDir.resolve("build.gradle"), """
                plugins {
                    id 'org.flowdigger.ooxml'
                    id 'org.flowdigger.xml'
                }

                tasks.register('bootstrapCanonicalSchematron', org.flowdigger.gradle.xml.SchematronBootstrapTask) {
                    def ooxmlExt = project.extensions.getByType(org.flowdigger.gradle.ooxml.OoXmlExtension)
                    schemaUrl(ooxmlExt.canonicalSchemaUrl.get())
                    output 'src/main/schematron/canonical-observation.sch'
                }

                tasks.register('validateCanonicalSchematron', org.flowdigger.gradle.xml.SchematronTask) {
                    dependsOn tasks.named('bootstrapCanonicalSchematron')
                    schema.set(layout.projectDirectory.file('src/main/schematron/canonical-observation.sch'))
                    source 'src/main/xml/canonical.xml'
                    outputDir.set(layout.buildDirectory.dir('reports/schematron'))
                    reportFormat.set(org.flowdigger.gradle.xml.validation.ReportFormat.SVRL_AND_JUNIT)
                    failOnError.set(true)
                }
                """, StandardCharsets.UTF_8);

        Files.writeString(projectDir.resolve("src/main/xml/canonical.xml"), """
                <document xmlns='http://flowdigger.org/canonical'>
                  <metadata>
                    <documentId>sample</documentId>
                    <version>1</version>
                    <sourceFile>sample.docx</sourceFile>
                    <documentType>DOCX</documentType>
                  </metadata>
                  <body>
                    <para source-path='/word/document/p[1]'>
                      <text>Hello</text>
                    </para>
                  </body>
                </document>
                """, StandardCharsets.UTF_8);

        BuildResult result = GradleRunner.create()
                .withProjectDir(projectDir.toFile())
                .withArguments("bootstrapCanonicalSchematron", "validateCanonicalSchematron")
                .withPluginClasspath()
                .build();

        assertTrue(result.getOutput().contains("BUILD SUCCESSFUL"));
        assertTrue(Files.exists(projectDir.resolve("src/main/schematron/canonical-observation.sch")));
        assertTrue(Files.exists(projectDir.resolve("build/reports/schematron/canonical.svrl.xml")));
    }

    @Test
    void supportsLegacyXmlOutputFlagInConsumerBuild() throws Exception {
        Path projectDir = tempDir.resolve("consumer-legacy");
        Files.createDirectories(projectDir.resolve("docs"));
        copyFixture(projectDir.resolve("docs"), "v2-diagrams.docx", "v2-diagrams.docx");

        Files.writeString(projectDir.resolve("settings.gradle"), "rootProject.name = 'ooxml-functional-legacy'\n", StandardCharsets.UTF_8);
        Files.writeString(projectDir.resolve("build.gradle"), """
                plugins {
                    id 'org.flowdigger.ooxml'
                }

                tasks.named('ooxmlToCanonical', org.flowdigger.gradle.ooxml.OoXmlToCanonicalTask) {
                    source(fileTree(layout.projectDirectory.dir('docs')) {
                        include '**/*.docx'
                    })
                    legacyXmlOutput.set(true)
                }
                """, StandardCharsets.UTF_8);

        BuildResult result = GradleRunner.create()
                .withProjectDir(projectDir.toFile())
                .withArguments("ooxmlToCanonical")
                .withPluginClasspath()
                .build();

        assertTrue(result.getOutput().contains("BUILD SUCCESSFUL"));
        assertTrue(Files.exists(projectDir.resolve("build/ooxml/canonical/v2-diagrams.xml1")));
        assertFalse(Files.exists(projectDir.resolve("build/ooxml/canonical/v2-diagrams_docx.zip")));
    }

    @Test
    void supportsXirTargetExtensionInConsumerBuild() throws Exception {
        Path projectDir = tempDir.resolve("consumer-xir");
        Files.createDirectories(projectDir.resolve("docs"));
        copyFixture(projectDir.resolve("docs"), "v1-benchmark.docx", "v1-benchmark.docx");

        Files.writeString(projectDir.resolve("settings.gradle"), "rootProject.name = 'ooxml-functional-xir'\n", StandardCharsets.UTF_8);
        Files.writeString(projectDir.resolve("build.gradle"), """
                plugins {
                    id 'org.flowdigger.ooxml'
                }

                tasks.named('ooxmlToCanonical', org.flowdigger.gradle.ooxml.OoXmlToCanonicalTask) {
                    source(fileTree(layout.projectDirectory.dir('docs')) {
                        include '**/*.docx'
                    })
                    targetExtension.set('.xir')
                }
                """, StandardCharsets.UTF_8);

        BuildResult result = GradleRunner.create()
                .withProjectDir(projectDir.toFile())
                .withArguments("ooxmlToCanonical")
                .withPluginClasspath()
                .build();

        assertTrue(result.getOutput().contains("BUILD SUCCESSFUL"));
        Path zip = projectDir.resolve("build/ooxml/canonical/v1-benchmark_docx.zip");
        assertTrue(Files.exists(zip));
        assertTrue(zipEntryExists(zip, "canonical.xir"));
    }

    @Test
    void preservesCanonicalTextWhenBeautifiedIsRequested() throws Exception {
        Path projectDir = tempDir.resolve("consumer-xir-format");
        Files.createDirectories(projectDir.resolve("docs"));
        copyFixture(projectDir.resolve("docs"), "v1-benchmark.docx", "v1-benchmark.docx");
        Files.writeString(projectDir.resolve("settings.gradle"), "rootProject.name = 'ooxml-format-test'\n");
        Files.writeString(projectDir.resolve("build.gradle"), """
                plugins { id 'org.flowdigger.ooxml' }
                tasks.named('ooxmlToCanonical') {
                    source(file('docs/v1-benchmark.docx'))
                    targetExtension.set('.xir')
                    outputFormat.set(providers.gradleProperty('format'))
                }
                tasks.register('flat', org.flowdigger.gradle.ooxml.OoXmlToCanonicalTask) {
                    source(file('docs/v1-benchmark.docx'))
                    outputDirectory.set(layout.buildDirectory.dir('flat'))
                    legacyXmlOutput.set(true)
                    targetExtension.set('.xir')
                    outputFormat.set(providers.gradleProperty('format'))
                }
                """);
        GradleRunner runner = GradleRunner.create().withProjectDir(projectDir.toFile()).withPluginClasspath();
        runner.withArguments("ooxmlToCanonical", "flat", "-Pformat=compact").build();
        String flat = Files.readString(projectDir.resolve("build/flat/v1-benchmark.xir"));
        Path zipPath = projectDir.resolve("build/ooxml/canonical/v1-benchmark_docx.zip");
        String zipped;
        try (ZipFile zip = new ZipFile(zipPath.toFile())) {
            zipped = new String(zip.getInputStream(zip.getEntry("canonical.xir")).readAllBytes(), StandardCharsets.UTF_8);
        }
        BuildResult result = runner.withArguments("ooxmlToCanonical", "flat", "-Pformat=beautified").build();
        assertTrue(result.getOutput().contains(":flat: using compact XIR"));
        assertTrue(result.getOutput().contains(":ooxmlToCanonical: using compact XIR"));
        assertEquals(flat, Files.readString(projectDir.resolve("build/flat/v1-benchmark.xir")));
        try (ZipFile zip = new ZipFile(zipPath.toFile())) {
            assertEquals(zipped, new String(zip.getInputStream(zip.getEntry("canonical.xir")).readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    private boolean zipEntryExists(Path zipPath, String entryName) throws Exception {
        try (ZipFile zipFile = new ZipFile(zipPath.toFile())) {
            return zipFile.getEntry(entryName) != null;
        }
    }

    private void copyFixture(Path targetDirectory, String fixtureName, String targetName) throws Exception {
        Files.createDirectories(targetDirectory);
        Path target = targetDirectory.resolve(targetName);
        try (InputStream input = getClass().getResourceAsStream("/ooxml/" + fixtureName)) {
            if (input == null) {
                throw new IllegalStateException("Missing fixture: " + fixtureName);
            }
            Files.copy(input, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
