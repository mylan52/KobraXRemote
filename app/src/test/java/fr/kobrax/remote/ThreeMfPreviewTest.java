package fr.kobrax.remote;

import org.junit.Test;
import static org.junit.Assert.*;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class ThreeMfPreviewTest {
    private static final String HEAD = "<model xmlns=\"http://schemas.microsoft.com/3dmanufacturing/core/2015/02\" " +
        "xmlns:p=\"http://schemas.microsoft.com/3dmanufacturing/production/2015/06\" ";
    private static final String TRIANGLE = "<mesh><vertices><vertex x=\"0\" y=\"0\" z=\"0\"/>" +
        "<vertex x=\"2\" y=\"0\" z=\"0\"/><vertex x=\"0\" y=\"1\" z=\"0\"/>" +
        "</vertices><triangles><triangle v1=\"0\" v2=\"1\" v3=\"2\"/></triangles></mesh>";

    private static String model(String resources, String build) {
        return HEAD + "unit=\"millimeter\"><resources>" + resources + "</resources><build>" + build + "</build></model>";
    }
    private static String object(String id, String content) {
        return "<object id=\"" + id + "\">" + content + "</object>";
    }
    private static String component(String id, String extra) {
        return "<component objectid=\"" + id + "\" " + extra + "/>";
    }
    private static String item(String id, String extra) {
        return "<item objectid=\"" + id + "\" " + extra + "/>";
    }
    private static byte[] zip(Map<String,String> files) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(buffer)) {
            for (Map.Entry<String,String> file : files.entrySet()) {
                zip.putNextEntry(new ZipEntry(file.getKey()));
                zip.write(file.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return buffer.toByteArray();
    }
    private static byte[] archive(String root) throws IOException {
        Map<String,String> files = new LinkedHashMap<>();
        files.put("3D/3dmodel.model", root);
        return zip(files);
    }

    @Test public void nestedExternalAssemblyIncludesFourInstancesAndComposesRotations() throws Exception {
        String child = model(object("1", TRIANGLE), "");
        String components = "<components>" +
            component("1", "p:path=\"/3D/Objects/part.model\" transform=\"1 0 0 0 1 0 0 0 1 0 0 0\"") +
            component("1", "p:path=\"/3D/Objects/part.model\" transform=\"1 0 0 0 1 0 0 0 1 10 0 0\"") +
            component("1", "p:path=\"/3D/Objects/part.model\" transform=\"1 0 0 0 1 0 0 0 1 20 0 0\"") +
            component("1", "p:path=\"/3D/Objects/part.model\" transform=\"1 0 0 0 1 0 0 0 1 30 0 0\"") +
            "</components>";
        String root = model(object("2", components) + object("3", "<components>" + component("2", "") + "</components>"),
            item("3", "transform=\"0 1 0 -1 0 0 0 0 1 50 60 2\""));
        Map<String,String> files = new LinkedHashMap<>();
        files.put("3D/Objects/part.model", child);
        files.put("3D/3dmodel.model", root);
        float[] points = ThreeMfPreview.read(zip(files));
        assertEquals(36, points.length);
        for (int i = 0; i < 4; i++) {
            float y = 60 + i * 10;
            assertArrayEquals(new float[]{50,y,2, 50,y+2,2, 49,y,2},
                java.util.Arrays.copyOfRange(points, i * 9, i * 9 + 9), 0.0001f);
        }
    }

    @Test public void sameObjectIdInDifferentPartsResolvesByPathAndNestedTransforms() throws Exception {
        String childA = model(object("1", TRIANGLE.replace("x=\"0\" y=\"0\" z=\"0\"", "x=\"2\" y=\"1\" z=\"1\"")), "");
        String childB = model(object("1", TRIANGLE.replace("x=\"2\"", "x=\"7\"")), "");
        String root = model(object("2", "<components>" +
            component("1", "p:path=\"/3D/Objects/a.model\" transform=\"0 1 0 -1 0 0 0 0 1 10 0 0\"") +
            component("1", "p:path=\"/3D/Objects/b.model\"") + "</components>") +
            object("3", "<components>" + component("2", "transform=\"1 0 0 0 1 0 0 0 1 0 5 0\"") + "</components>"),
            item("3", "transform=\"0 1 0 -1 0 0 0 0 1 100 20 0\""));
        Map<String,String> files = new LinkedHashMap<>();
        files.put("3D/3dmodel.model", root);
        files.put("3D/Objects/a.model", childA);
        files.put("3D/Objects/b.model", childB);
        float[] points = ThreeMfPreview.read(zip(files));
        assertEquals(18, points.length);
        assertArrayEquals(new float[]{93,29,1}, java.util.Arrays.copyOfRange(points,0,3), 0.0001f);
        assertArrayEquals(new float[]{95,27,0}, java.util.Arrays.copyOfRange(points,12,15), 0.0001f);
    }

    @Test public void startPartRelationshipOverridesConventionalDecoyAndDetectsPlates() throws Exception {
        Map<String,String> files = new LinkedHashMap<>();
        files.put("3D/3dmodel.model", model(object("1", TRIANGLE), item("1", "")));
        files.put("3D/Actual Project.model", model(object("1", TRIANGLE),
            item("1", "transform=\"1 0 0 0 1 0 0 0 1 10 20 30\"")));
        files.put("_rels/.rels", "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            "<Relationship Id=\"rel1\" Type=\"http://schemas.microsoft.com/3dmanufacturing/2013/01/3dmodel\" Target=\"/3D/Actual%20Project.model\"/>" +
            "</Relationships>");
        files.put("Metadata/model_settings.config", "<config><plate><metadata key=\"plater_id\" value=\"4\"/>" +
            "<metadata key=\"plater_name\" value=\"Quatre pièces\"/><model_instance/><model_instance/><model_instance/><model_instance/>" +
            "</plate><plate><metadata key=\"plater_id\" value=\"1\"/><model_instance/></plate>" +
            "<plate><metadata key=\"plater_id\" value=\"2\"/></plate></config>");
        ThreeMfPreview.Project project = ThreeMfPreview.readProject(zip(files));
        assertArrayEquals(new float[]{10,20,30,12,20,30,10,21,30}, project.points, 0.0001f);
        assertEquals(2, project.plates.size());
        assertEquals(1, project.plates.get(0).number);
        assertEquals(4, project.plates.get(1).number);
        assertEquals(4, project.plates.get(1).instances);
        assertEquals("Quatre pièces", project.plates.get(1).name);
    }

    @Test public void externalStartPartRelIsRejected() throws Exception {
        Map<String,String> files = new LinkedHashMap<>();
        files.put("3D/3dmodel.model", model(object("1", TRIANGLE), item("1", "")));
        files.put("_rels/.rels", "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            "<Relationship Id=\"rel1\" Type=\"http://schemas.microsoft.com/3dmanufacturing/2013/01/3dmodel\" TargetMode=\"External\" Target=\"https://example.invalid/x.model\"/>" +
            "</Relationships>");
        assertThrows(IOException.class, () -> ThreeMfPreview.read(zip(files)));
    }

    @Test public void ignoresUnreferencedResourcesAndAppliesUnit() throws Exception {
        String root = model(object("1", TRIANGLE) + object("2", TRIANGLE),
            item("2", "transform=\"1 0 0 0 1 0 0 0 1 1 0 0\"")).replace("millimeter", "centimeter");
        assertArrayEquals(new float[]{10,0,0,30,0,0,10,10,0}, ThreeMfPreview.read(archive(root)), 0.0001f);
    }

    @Test public void reflectedMeshRetainsFaceWinding() throws Exception {
        String root = model(object("1", TRIANGLE), item("1", "transform=\"-1 0 0 0 1 0 0 0 1 0 0 0\""));
        assertArrayEquals(new float[]{0,0,0,0,1,0,-2,0,0}, ThreeMfPreview.read(archive(root)), 0.0001f);
    }

    @Test public void missingReferenceFailsRatherThanShowingAnUnrelatedPart() throws Exception {
        assertThrows(IOException.class, () -> ThreeMfPreview.read(archive(model(object("1", TRIANGLE), item("9", "")))));
    }

    @Test public void cycleIsRejected() throws Exception {
        String root = model(object("1", "<components>" + component("1", "") + "</components>"), item("1", ""));
        assertThrows(IOException.class, () -> ThreeMfPreview.read(archive(root)));
    }

    @Test public void malformedTransformIsNotSilentlyIgnored() throws Exception {
        assertThrows(IOException.class, () -> ThreeMfPreview.read(archive(model(object("1", TRIANGLE),
            item("1", "transform=\"1 0 not-a-number\"")))));
    }

    @Test public void rejectsDtdWithoutResolvingAnExternalEntity() throws Exception {
        String root = "<!DOCTYPE model [<!ENTITY x SYSTEM \"file:///never-read-this\">]>" +
            model(object("1", TRIANGLE), item("1", ""));
        assertThrows(IOException.class, () -> ThreeMfPreview.read(archive(root)));
    }

    @Test public void expansionLimitRejectsRecursiveFanout() throws Exception {
        StringBuilder resources = new StringBuilder(object("1", TRIANGLE));
        for (int i = 2; i < 20; i++) {
            String ref = component(String.valueOf(i-1), "");
            resources.append(object(String.valueOf(i), "<components>" + ref + ref + "</components>"));
        }
        assertThrows(IOException.class, () -> ThreeMfPreview.read(archive(model(resources.toString(), item("19", "")))));
    }

    @Test public void invalidTriangleIndexIsRejected() throws Exception {
        String root = model(object("1", TRIANGLE.replace("v3=\"2\"", "v3=\"999\"")), item("1", ""));
        assertThrows(IOException.class, () -> ThreeMfPreview.read(archive(root)));
    }
}
