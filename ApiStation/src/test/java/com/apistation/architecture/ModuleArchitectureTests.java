package com.apistation.architecture;

import com.apistation.common.api.architecture.ApiStationModule;
import com.apistation.common.api.architecture.ModuleLayer;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class ModuleArchitectureTests {

    private static final String BASE_PACKAGE = "com.apistation";

    private static final List<ModuleDefinition> MODULES = List.of(
            new ModuleDefinition("auth", "身份与权限"),
            new ModuleDefinition("product", "商品"),
            new ModuleDefinition("order", "订单"),
            new ModuleDefinition("wallet", "钱包"),
            new ModuleDefinition("provider", "供应商"),
            new ModuleDefinition("message", "短信"),
            new ModuleDefinition("openapi", "开放接口"),
            new ModuleDefinition("risk", "风控"),
            new ModuleDefinition("identity", "身份信息"),
            new ModuleDefinition("admin", "管理后台"),
            new ModuleDefinition("common", "公共基础")
    );

    private static final List<LayerDefinition> LAYERS = List.of(
            new LayerDefinition("api", ModuleLayer.Type.API),
            new LayerDefinition("internal", ModuleLayer.Type.INTERNAL),
            new LayerDefinition("internal.application", ModuleLayer.Type.APPLICATION),
            new LayerDefinition("internal.domain", ModuleLayer.Type.DOMAIN),
            new LayerDefinition("internal.infrastructure", ModuleLayer.Type.INFRASTRUCTURE),
            new LayerDefinition("internal.web", ModuleLayer.Type.WEB)
    );

    private static final JavaClasses PRODUCTION_CLASSES = new ClassFileImporter()
            .withImportOption(new ImportOption.DoNotIncludeTests())
            .importPackages(BASE_PACKAGE);

    @Test
    void allModulesDeclareTheRequiredPackageStructure() throws ClassNotFoundException {
        for (ModuleDefinition module : MODULES) {
            Package modulePackage = loadPackage(BASE_PACKAGE + "." + module.code());
            ApiStationModule moduleAnnotation = modulePackage.getAnnotation(ApiStationModule.class);

            assertNotNull(moduleAnnotation, () -> module.code() + " 缺少 @ApiStationModule");
            assertEquals(module.code(), moduleAnnotation.value());
            assertEquals(module.displayName(), moduleAnnotation.displayName());

            for (LayerDefinition layer : LAYERS) {
                Package layerPackage = loadPackage(
                        BASE_PACKAGE + "." + module.code() + "." + layer.packageSuffix());
                ModuleLayer layerAnnotation = layerPackage.getAnnotation(ModuleLayer.class);

                assertNotNull(layerAnnotation,
                        () -> module.code() + "." + layer.packageSuffix() + " 缺少 @ModuleLayer");
                assertEquals(layer.type(), layerAnnotation.value());
            }
        }
    }

    @Test
    void modulesMustNotAccessAnotherModulesInternalPackages() {
        for (ModuleDefinition target : MODULES) {
            String targetModule = BASE_PACKAGE + "." + target.code() + "..";
            String targetInternal = BASE_PACKAGE + "." + target.code() + ".internal..";

            noClasses()
                    .that().resideOutsideOfPackage(targetModule)
                    .should().dependOnClassesThat().resideInAPackage(targetInternal)
                    .because("其他模块只能依赖 " + target.code() + ".api 中的公开契约")
                    .check(PRODUCTION_CLASSES);
        }
    }

    @Test
    void publicApisMustNotExposeInternalTypes() {
        noClasses()
                .that().resideInAPackage("..api..")
                .should().dependOnClassesThat().resideInAPackage("..internal..")
                .because("公开 API 不能泄露内部实现类型")
                .check(PRODUCTION_CLASSES);
    }

    @Test
    void providerApiMustRemainIndependentOfFrameworksAndVendorSdks() {
        classes()
                .that().resideInAPackage("com.apistation.provider.api..")
                .should().onlyDependOnClassesThat().resideInAnyPackage(
                        "java..",
                        "com.apistation.provider.api..",
                        "com.apistation.common.api..")
                .because("供应商公开契约只能包含 JDK 类型和本地稳定 API，不能泄露框架或上游 SDK")
                .check(PRODUCTION_CLASSES);
    }

    @Test
    void mockProviderMustRemainInMemoryAndIndependentOfExternalClients() {
        classes()
                .that().haveSimpleName("MockSmsProvider")
                .should().onlyDependOnClassesThat().resideInAnyPackage(
                        "java..",
                        "com.apistation.provider.api..",
                        "com.apistation.provider.internal.infrastructure..",
                        "org.springframework.beans.factory.annotation..",
                        "org.springframework.boot.context.properties..",
                        "org.springframework.stereotype..",
                        "org.springframework.context.annotation..")
                .because("P3-002 Mock 只能使用内存状态，不能访问数据库、Redis 或外部 HTTP")
                .check(PRODUCTION_CLASSES);
    }

    @Test
    void layerDependenciesMustPointInward() {
        noClasses()
                .that().resideInAPackage("..internal.domain..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "..internal.application..",
                        "..internal.infrastructure..",
                        "..internal.web..")
                .because("领域层必须保持独立")
                .check(PRODUCTION_CLASSES);

        noClasses()
                .that().resideInAPackage("..internal.application..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "..internal.infrastructure..",
                        "..internal.web..")
                .because("应用层不能依赖基础设施层或 Web 层")
                .check(PRODUCTION_CLASSES);

        noClasses()
                .that().resideInAPackage("..internal.infrastructure..")
                .should().dependOnClassesThat().resideInAPackage("..internal.web..")
                .because("基础设施层不能依赖 Web 层")
                .check(PRODUCTION_CLASSES);

        noClasses()
                .that().resideInAPackage("..internal.web..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "..internal.domain..",
                        "..internal.infrastructure..")
                .because("Web 层应通过应用层调用业务能力")
                .check(PRODUCTION_CLASSES);
    }

    @Test
    void topLevelModulesMustBeFreeOfCycles() {
        slices()
                .matching(BASE_PACKAGE + ".(*)..")
                .should().beFreeOfCycles()
                .check(PRODUCTION_CLASSES);
    }

    private Package loadPackage(String packageName) throws ClassNotFoundException {
        return Class.forName(packageName + ".package-info").getPackage();
    }

    private record ModuleDefinition(String code, String displayName) {
    }

    private record LayerDefinition(String packageSuffix, ModuleLayer.Type type) {
    }
}
