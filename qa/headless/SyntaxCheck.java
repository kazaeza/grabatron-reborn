import com.sun.source.util.JavacTask;
import javax.tools.*;
import java.util.Arrays;

/** Syntax validation only: no proprietary dependencies are needed for JavacTask.parse(). */
public class SyntaxCheck {
    public static void main(String[] args) throws Exception {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) throw new IllegalStateException("JDK compiler required");
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        try (StandardJavaFileManager fm = compiler.getStandardFileManager(diagnostics, null, null)) {
            JavacTask task = (JavacTask) compiler.getTask(null, fm, diagnostics,
                    Arrays.asList("-proc:none"), null, fm.getJavaFileObjectsFromStrings(Arrays.asList(args)));
            task.parse();
            int errors = 0;
            for (Diagnostic<?> diagnostic : diagnostics.getDiagnostics()) {
                if (diagnostic.getKind() == Diagnostic.Kind.ERROR) {
                    System.err.println(diagnostic);
                    errors++;
                }
            }
            if (errors != 0) throw new AssertionError(errors + " syntax errors");
            System.out.println("Parsed " + args.length + " production Java files (syntax only)");
        }
    }
}
