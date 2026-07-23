package com.paicli.rag;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.ImportDeclaration;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.type.ClassOrInterfaceType;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 负责分析代码结构关系（用于构建代码知识图谱）
 * 代码分析器：读取一个 Java 文件，基于 JavaParser AST 构建代码关系图谱
 * <p>
 * 提取的关系类型：
 * - extends：类继承
 * - implements：接口实现
 * - imports：导入依赖
 * - calls：方法调用（简化版，只记录同项目内的调用）
 * - contains：类包含方法
 */
public class CodeAnalyzer {
//    这里初始化一个 Java 解析器。
    private final JavaParser parser = new JavaParser(
            new ParserConfiguration().setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_17));

    /**
     * 分析单个 Java 文件，提取所有代码关系
     */
    public List<CodeRelation> analyzeFile(Path filePath) throws IOException {
        String content = Files.readString(filePath);
        String relativePath = filePath.toString();
        List<CodeRelation> relations = new ArrayList<>();

        ParseResult<CompilationUnit> result = parser.parse(content);
        if (!result.isSuccessful() || result.getResult().isEmpty()) {
            return relations;
        }
        //获取AST根节点，获取整个关系树
        CompilationUnit cu = result.getResult().get();

        // 提取导入关系
        extractImports(relativePath, cu, relations);

        // 提取类级别关系（extends, implements, contains）
        extractClassRelations(relativePath, cu, relations);

        return relations;
    }

    private void extractImports(String filePath, CompilationUnit cu, List<CodeRelation> relations) {
        for (ImportDeclaration imp : cu.getImports()) {
            //获取完整import路径，importName="dao.UserDao"
            String importName = imp.getNameAsString();
            //获取简单类名UserDao
            String simpleName = importName.substring(importName.lastIndexOf('.') + 1);
            // 只记录非 JDK 导入（作为项目内依赖的近似判断）
            /**
             * 排除：
             * import java.util.List;
             * import javax.swing.JFrame;
             */
            if (!importName.startsWith("java.") && !importName.startsWith("javax.")) {
                relations.add(new CodeRelation(
                        filePath, "file", null, simpleName, "imports"));
            }
            /**
             * {
             *  source:"UserService.java",
             *  sourceType:"file",
             *  target:"UserDao",
             *  relation:"imports"
             * }
             */
        }
    }

    private void extractClassRelations(String filePath, CompilationUnit cu, List<CodeRelation> relations) {
        cu.findAll(ClassOrInterfaceDeclaration.class).forEach(clazz -> {
            String className = clazz.getNameAsString();

            // extends 关系
            clazz.getExtendedTypes().forEach(ext -> {
                relations.add(new CodeRelation(
                        filePath, className, null, ext.getNameAsString(), "extends"));
            });

            // implements 关系
            clazz.getImplementedTypes().forEach(impl -> {
                relations.add(new CodeRelation(
                        filePath, className, null, impl.getNameAsString(), "implements"));
            });

            // contains 关系：类包含方法
            clazz.getMethods().forEach(method -> {
                String methodName = method.getNameAsString();
                relations.add(new CodeRelation(
                        filePath, className, filePath, className + "." + methodName, "contains"));
            });

            // calls 关系：方法调用（简化处理，只记录方法名）
//            clazz.findAll(MethodCallExpr.class).forEach(call -> {
//                String callee = call.getNameAsString();
//                // 尝试获取调用者方法
//                Optional<MethodDeclaration> parentMethod = findParentMethod(call);
//                if (parentMethod.isPresent()) {
//                    String caller = className + "." + parentMethod.get().getNameAsString();
//                    relations.add(new CodeRelation(
//                            filePath, caller, null, callee, "calls"));
//                }
//            });
            // calls关系：记录完整调用对象和方法名
            clazz.findAll(MethodCallExpr.class).forEach(call -> {

                String callerMethodName = call.getNameAsString();

                // 获取调用对象
                String scopeName = call.getScope()
                        .map(scope -> scope.toString())
                        .orElse(className);

                // 形成完整调用目标
                String callee;

                if (scopeName.equals(className)) {
                    // 类内部方法调用
                    callee = className + "." + callerMethodName;
                } else {
                    // 对象调用，例如 userDao.save()
                    callee = scopeName + "." + callerMethodName;
                }


                // 找调用者方法
                Optional<MethodDeclaration> parentMethod =
                        findParentMethod(call);


                if (parentMethod.isPresent()) {

                    String caller =
                            className + "." +
                                    parentMethod.get().getNameAsString();

                    relations.add(
                            new CodeRelation(
                                    filePath,
                                    caller,
                                    null,
                                    callee,
                                    "calls"
                            )
                    );
                }
            });
        });
    }
    //从当前AST节点向上寻找最近的方法声明。
    //什么是方法声明？
    /**
     *public int add(int a, int b) {
     *     return a + b;
     * }
     * 这一整段就是一个方法声明。
     */
    private Optional<MethodDeclaration> findParentMethod(Node node) {
        Node current = node;
        while (current != null) {
            //判断当前 AST 节点 current 是否是一个方法声明节点，如果是，则直接把它转换成 MethodDeclaration 类型，并返回。
            /**
             * 等价于：
             * if (current instanceof MethodDeclaration) {
             *
             *     MethodDeclaration method =
             *         (MethodDeclaration) current;
             *
             * }
             */
            if (current instanceof MethodDeclaration method) {
                return Optional.of(method);
            }
            current = current.getParentNode().orElse(null);
        }
        return Optional.empty();
    }
}
