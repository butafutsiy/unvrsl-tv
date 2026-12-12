import javax.tools.*;
import com.sun.source.util.JavacTask;
import java.util.*;
public class ParseJava {public static void main(String[] args)throws Exception{JavaCompiler c=ToolProvider.getSystemJavaCompiler();DiagnosticCollector<JavaFileObject> d=new DiagnosticCollector<>();try(StandardJavaFileManager f=c.getStandardFileManager(d,null,null)){JavacTask task=(JavacTask)c.getTask(null,f,d,List.of("-proc:none"),null,f.getJavaFileObjectsFromStrings(Arrays.asList(args)));task.parse();for(var issue:d.getDiagnostics())System.out.println(issue);if(d.getDiagnostics().stream().anyMatch(x->x.getKind()==Diagnostic.Kind.ERROR))System.exit(1);System.out.println("PASS: Java source syntax (not Android API type checking)");}}}
