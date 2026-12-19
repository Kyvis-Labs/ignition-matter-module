package com.matter.ignition.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import com.inductiveautomation.ignition.common.model.values.BasicQualifiedValue;
import com.inductiveautomation.ignition.common.model.values.QualityCode;
import com.inductiveautomation.ignition.common.sqltags.model.types.DataType;
import com.inductiveautomation.ignition.common.tags.config.TagConfigurationModel;
import com.inductiveautomation.ignition.common.tags.config.model.TagConfigQuery;
import com.inductiveautomation.ignition.common.tags.model.SecurityContext;
import com.inductiveautomation.ignition.common.tags.model.TagPath;
import com.inductiveautomation.ignition.common.tags.model.WriteResult;
import com.inductiveautomation.ignition.common.tags.paths.BasicTagPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MatterTagProviderTest {

    private MatterTagProvider provider;

    @BeforeEach
    void setUp() {
        LicenseGate.setLicensed(true);
        provider = new MatterTagProvider(null, "matter-test", MatterTagProviderSettings.DEFAULT);
        provider.putTag("Server/Connected", DataType.Boolean, false);
        provider.putTag("Commands/CommissionCode", DataType.String, "old-code");
        provider.putTag("Lamp/Nodes/Light/OnOff/OnOff", DataType.Boolean, true);
    }

    @AfterEach
    void tearDown() {
        LicenseGate.reset();
    }

    @Test
    void writeAsyncReturnsWriteResultWithPreviousValue() throws Exception {
        TagPath codePath = new BasicTagPath("matter-test", List.of("Commands", "CommissionCode"));
        List<WriteResult> results = provider.writeAsync(
                List.of(codePath),
                List.of(new BasicQualifiedValue("1234-567-8901")),
                SecurityContext.emptyContext()).get();

        assertEquals(1, results.size());
        assertEquals(QualityCode.Good, results.get(0).quality());
        assertEquals("old-code", results.get(0).previousValue().getValue());

        var readBack = provider.readAsync(List.of(codePath), SecurityContext.emptyContext()).get();
        assertEquals("1234-567-8901", readBack.get(0).getValue());
    }

    @Test
    void writeAsyncRefusesWhenUnlicensed() throws Exception {
        LicenseGate.setLicensed(false);
        TagPath codePath = new BasicTagPath("matter-test", List.of("Commands", "CommissionCode"));
        List<WriteResult> results = provider.writeAsync(
                List.of(codePath),
                List.of(new BasicQualifiedValue("9999")),
                SecurityContext.emptyContext()).get();

        assertEquals(1, results.size());
        assertTrue(results.get(0).quality().isNotGood());
        assertEquals(LicenseGate.STOPPED, results.get(0).quality().getDiagnosticMessage());
        assertNull(results.get(0).previousValue());
    }

    @Test
    void getTagConfigsRespectsRecursiveAndGetChildren() throws Exception {
        TagPath root = new BasicTagPath("matter-test");
        TagPath lamp = new BasicTagPath("matter-test", List.of("Lamp"));

        // Non-recursive, getChildren=false: returns Lamp folder with no children
        List<TagConfigurationModel> shallow = provider.getTagConfigsAsync(
                TagConfigQuery.builder().tagPaths(List.of(lamp)).recursive(false).getChildren(false).build()).get();
        assertEquals(1, shallow.size());
        assertEquals("Lamp", shallow.get(0).getName());
        assertTrue(shallow.get(0).getChildren().isEmpty());

        // Recursive, getChildren=false: returns Lamp folder with nested subtree
        List<TagConfigurationModel> deep = provider.getTagConfigsAsync(
                TagConfigQuery.builder().tagPaths(List.of(lamp)).recursive(true).getChildren(false).build()).get();
        assertEquals(1, deep.size());
        assertEquals(1, deep.get(0).getChildren().size());
        assertEquals("Nodes", deep.get(0).getChildren().get(0).getName());
        assertEquals(1, deep.get(0).getChildren().get(0).getChildren().size());

        // getChildren=true, recursive=false: returns direct children of root without their descendants
        List<TagConfigurationModel> rootChildren = provider.getTagConfigsAsync(
                TagConfigQuery.builder().tagPaths(List.of(root)).recursive(false).getChildren(true).build()).get();
        assertEquals(List.of("Commands", "Lamp", "Server"),
                rootChildren.stream().map(TagConfigurationModel::getName).toList());
        assertTrue(rootChildren.stream().allMatch(c -> c.getChildren().isEmpty()));

        // getChildren=true, recursive=true: returns direct children with their nested subtrees
        List<TagConfigurationModel> rootChildrenDeep = provider.getTagConfigsAsync(
                TagConfigQuery.builder().tagPaths(List.of(root)).recursive(true).getChildren(true).build()).get();
        assertEquals(3, rootChildrenDeep.size());
        assertEquals(1, rootChildrenDeep.get(0).getChildren().size()); // Commands/CommissionCode
        assertEquals(1, rootChildrenDeep.get(1).getChildren().size()); // Lamp/Nodes/...
        assertEquals(1, rootChildrenDeep.get(2).getChildren().size()); // Server/Connected
    }

    @Test
    void getTagConfigsOmitsMissingPaths() throws Exception {
        TagPath missing = new BasicTagPath("matter-test", List.of("DoesNotExist"));
        assertTrue(provider.getTagConfigsAsync(
                TagConfigQuery.builder().tagPaths(List.of(missing)).recursive(false).getChildren(false).build())
                .get().isEmpty());
        assertTrue(provider.getTagConfigsAsync(
                TagConfigQuery.builder().tagPaths(List.of(missing)).recursive(true).getChildren(true).build())
                .get().isEmpty());
    }
}
