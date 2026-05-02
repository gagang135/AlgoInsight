package com.algoinsight.service;

import com.github.javaparser.StaticJavaParser;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.tools.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Compiles user-submitted Java source into a temp directory. */
@Service
public class CompilerService {

    @Value("${algoinsight.workdir}")
    private String workdir;

    public record CompileResult(boolean ok, List<String> errors,
                                Path classDir, String mainClassName,
                                Path sourceFile) {}

    public CompileResult compile(String source) throws IOException {
        String className = extractMainClassName(source);
        Path baseDir = Paths.get(workdir, "session-" + UUID.randomUUID());
        Files.createDirectories(baseDir);

        Path srcFile = baseDir.resolve(className + ".java");
        Files.writeString(srcFile, source, StandardCharsets.UTF_8);

        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            return new CompileResult(false,
                    List.of("No JDK JavaCompiler available. Run with a JDK, not JRE."),
                    baseDir, className, srcFile);
        }
        DiagnosticCollector<JavaFileObject> diags = new DiagnosticCollector<>();
        try (StandardJavaFileManager fm = compiler.getStandardFileManager(diags, Locale.ROOT, StandardCharsets.UTF_8)) {
            fm.setLocation(StandardLocation.CLASS_OUTPUT, List.of(baseDir.toFile()));
            Iterable<? extends JavaFileObject> units = fm.getJavaFileObjectsFromFiles(List.of(srcFile.toFile()));
            // -g produces debug info needed by JDI to read local variable names
            List<String> options = List.of("-g", "-proc:none");
            boolean ok = compiler.getTask(null, fm, diags, options, null, units).call();
            List<String> errors = new ArrayList<>();
            for (Diagnostic<? extends JavaFileObject> d : diags.getDiagnostics()) {
                if (d.getKind() == Diagnostic.Kind.ERROR) {
                    errors.add("Line " + d.getLineNumber() + ": " + d.getMessage(Locale.ROOT));
                }
            }
            return new CompileResult(ok, errors, baseDir, className, srcFile);
        }
    }

    private String extractMainClassName(String source) {
        try {
            CompilationUnit cu = StaticJavaParser.parse(source);
            return cu.findAll(ClassOrInterfaceDeclaration.class).stream()
                    .filter(c -> !c.isInterface())
                    .filter(c -> c.getMethods().stream().anyMatch(m ->
                            m.getNameAsString().equals("main") && m.isStatic()
                    ))
                    .map(c -> c.getNameAsString())
                    .findFirst()
                    .orElse("Main");
        } catch (Exception e) {
            return "Main";
        }
    }
}
