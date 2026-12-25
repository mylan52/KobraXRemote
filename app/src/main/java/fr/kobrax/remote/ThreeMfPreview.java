package fr.kobrax.remote;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.util.Locale;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.xml.parsers.SAXParserFactory;
import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.XMLReader;
import org.xml.sax.ext.DefaultHandler2;

/** Bounded, geometry-only 3MF preview. The original package is never modified. */
final class ThreeMfPreview {
    private static final int MAX_TRIANGLES = 100_000;
    private static final int MAX_VERTICES = 300_000;
    private static final int MAX_MODEL_BYTES = 64 * 1024 * 1024;
    private static final long MAX_ARCHIVE_BYTES = 128L * 1024 * 1024;
    private static final int MAX_ENTRIES = 2048;
    private static final int MAX_REFERENCES = 20_000;
    private static final int MAX_DEPTH = 64;
    private static final String ROOT = "3D/3dmodel.model";
    private static final String RELS = "_rels/.rels";
    private static final String SETTINGS = "Metadata/model_settings.config";
    private static final String REL_NS = "http://schemas.openxmlformats.org/package/2006/relationships";
    private static final String MODEL_REL = "http://schemas.microsoft.com/3dmanufacturing/2013/01/3dmodel";
    private static final int MAX_METADATA_BYTES = 2 * 1024 * 1024;
    private static final String CORE = "http://schemas.microsoft.com/3dmanufacturing/core/2015/02";
    private static final String PRODUCTION = "http://schemas.microsoft.com/3dmanufacturing/production/2015/06";

    private ThreeMfPreview() {}

    static final class PlateInfo {
        final int number, instances;
        final String name;
        PlateInfo(int number, int instances, String name) {
            this.number = number; this.instances = instances; this.name = name;
        }
    }

    static final class Project {
        final float[] points;
        final List<PlateInfo> plates;
        Project(float[] points, List<PlateInfo> plates) {
            this.points = points; this.plates = plates;
        }
    }

    static float[] read(byte[] archive) throws IOException { return readProject(archive).points; }

    static Project readProject(byte[] archive) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        Map<String, byte[]> metadata = new LinkedHashMap<>();
        long archiveBytes = 0;
        int modelBytes = 0;
        int entryCount = 0;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archive))) {
            byte[] buffer = new byte[16384];
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (++entryCount > MAX_ENTRIES) throw invalid("Trop d’entrées dans l’archive");
                boolean model = !entry.isDirectory() && entry.getName().toLowerCase(Locale.ROOT).endsWith(".model");
                boolean meta = !entry.isDirectory() && (entry.getName().equals(RELS) || entry.getName().equals(SETTINGS));
                ByteArrayOutputStream xml = model || meta ? new ByteArrayOutputStream() : null;
                int count;
                while ((count = zip.read(buffer)) != -1) {
                    archiveBytes += count;
                    if (archiveBytes > MAX_ARCHIVE_BYTES) throw invalid("Archive décompressée trop volumineuse");
                    if (model) {
                        modelBytes += count;
                        if (modelBytes > MAX_MODEL_BYTES) throw invalid("Données de modèle trop volumineuses");
                        xml.write(buffer, 0, count);
                    } else if (meta && xml != null) {
                        if (xml.size() + count > MAX_METADATA_BYTES) {
                            if (entry.getName().equals(RELS)) throw invalid("Relations trop volumineuses");
                            xml = null; // Optional plate metadata; never infer scope from truncated data.
                        } else xml.write(buffer, 0, count);
                    }
                }
                if (model && entries.put(path(entry.getName()), xml.toByteArray()) != null)
                    throw invalid("Fichier modèle dupliqué");
                if (meta && xml != null && metadata.put(entry.getName(), xml.toByteArray()) != null)
                    throw invalid("Métadonnées dupliquées");
            }
        }
        String root = metadata.containsKey(RELS) ? rootRelationship(metadata.get(RELS)) :
            entries.containsKey(ROOT) ? ROOT : entries.size() == 1 ? entries.keySet().iterator().next() : null;
        if (root == null || !entries.containsKey(root)) throw invalid("Modèle racine introuvable");
        List<PlateInfo> plates = new ArrayList<>();
        if (metadata.containsKey(SETTINGS)) {
            try { plates = plateInfo(metadata.get(SETTINGS)); } catch (IOException ignored) {
                // Optional vendor metadata never changes or invalidates the geometric view.
            }
        }
        return new Project(new Resolver(entries).resolve(root), plates);
    }

    private static String path(String value) throws IOException {
        String result = value.startsWith("/") ? value.substring(1) : value;
        if (result.isEmpty() || result.contains("\\") || result.contains(":") ||
                result.contains("?") || result.contains("#")) throw invalid("Chemin de modèle invalide");
        for (String part : result.split("/", -1))
            if (part.isEmpty() || part.equals(".") || part.equals(".."))
                throw invalid("Chemin de modèle invalide");
        return result;
    }

    private static String referencePath(String value) throws IOException {
        try {
            URI uri = new URI(value);
            if (uri.isAbsolute() || uri.getRawAuthority() != null || uri.getRawQuery() != null || uri.getRawFragment() != null)
                throw invalid("Référence de fichier externe");
            return path(uri.getPath());
        } catch (java.net.URISyntaxException e) {
            throw invalid("Référence de fichier invalide");
        }
    }

    private static abstract class SecureHandler extends DefaultHandler2 {
        @Override public void startDTD(String name, String publicId, String systemId) throws SAXException {
            throw new SAXException("DTD interdite");
        }
        @Override public InputSource resolveEntity(String publicId, String systemId) throws SAXException {
            throw new SAXException("Entité externe interdite");
        }
        @Override public InputSource resolveEntity(String name, String publicId, String baseURI, String systemId) throws SAXException {
            throw new SAXException("Entité externe interdite");
        }
    }

    private static void parseXml(byte[] bytes, SecureHandler handler) throws IOException {
        try {
            SAXParserFactory factory = SAXParserFactory.newInstance();
            factory.setNamespaceAware(true);
            XMLReader reader = factory.newSAXParser().getXMLReader();
            reader.setProperty("http://xml.org/sax/properties/lexical-handler", handler);
            reader.setEntityResolver(handler);
            reader.setContentHandler(handler);
            reader.setErrorHandler(handler);
            reader.parse(new InputSource(new ByteArrayInputStream(bytes)));
        } catch (Exception e) {
            throw new IOException("3MF : XML invalide", e);
        }
    }

    private static String rootRelationship(byte[] data) throws IOException {
        List<String> roots = new ArrayList<>();
        parseXml(data, new SecureHandler() {
            @Override public void startElement(String uri, String name, String qName, Attributes a) throws SAXException {
                if (REL_NS.equals(uri) && name.equals("Relationship") && MODEL_REL.equals(a.getValue("Type"))) {
                    if ("External".equalsIgnoreCase(a.getValue("TargetMode")) || a.getValue("Target") == null)
                        throw new SAXException("Relation de modèle externe ou absente");
                    roots.add(a.getValue("Target"));
                }
            }
        });
        if (roots.size() != 1) throw invalid("Relation de modèle racine absente ou ambiguë");
        return referencePath(roots.get(0));
    }

    private static List<PlateInfo> plateInfo(byte[] data) throws IOException {
        List<PlateInfo> plates = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        parseXml(data, new SecureHandler() {
            int depth, plateDepth = -1, number, instances;
            String label;
            @Override public void startElement(String uri, String name, String qName, Attributes a) throws SAXException {
                if (++depth > MAX_DEPTH) throw new SAXException("XML trop imbriqué");
                if (name.equals("plate") && plateDepth == -1) {
                    plateDepth = depth; number = 0; instances = 0; label = "";
                } else if (plateDepth >= 0 && depth == plateDepth + 1) {
                    if (name.equals("model_instance")) instances++;
                    if (name.equals("metadata")) {
                        String value = a.getValue("value");
                        if ("plater_id".equals(a.getValue("key"))) number = Integer.parseInt(value);
                        if ("plater_name".equals(a.getValue("key")) && value != null)
                            label = value.substring(0, Math.min(80, value.length()));
                    }
                }
            }
            @Override public void endElement(String uri, String name, String qName) throws SAXException {
                if (depth == plateDepth && name.equals("plate")) {
                    if (number < 1 || number > 99 || !seen.add(number))
                        throw new SAXException("Numéro de plateau invalide");
                    if (instances > 0) plates.add(new PlateInfo(number, instances, label));
                    plateDepth = -1;
                }
                depth--;
            }
        });
        plates.sort((a,b) -> Integer.compare(a.number, b.number));
        return plates;
    }

    private static IOException invalid(String detail) {
        return new IOException("3MF : " + detail);
    }

    private static final class Ref {
        final String id, path;
        final double[] matrix;
        Ref(String id, String path, double[] matrix) {
            this.id = id; this.path = path; this.matrix = matrix;
        }
    }

    private static final class Object3D {
        final List<Float> vertices = new ArrayList<>();
        final List<Integer> indices = new ArrayList<>();
        final List<Ref> components = new ArrayList<>();
    }

    private static final class Model {
        final Map<String, Object3D> objects = new LinkedHashMap<>();
        final List<Ref> items = new ArrayList<>();
        double unit = 1;
    }

    private static final class Resolver {
        final Map<String, byte[]> entries;
        final Map<String, Model> models = new LinkedHashMap<>();
        final Set<String> stack = new HashSet<>();
        float[] output = new float[9000];
        int size, vertexCount, indexCount, referenceCount, expandedCount;

        Resolver(Map<String, byte[]> entries) { this.entries = entries; }

        float[] resolve(String root) throws IOException {
            Model model = load(root);
            if (model.items.isEmpty()) throw invalid("Aucun objet dans le build");
            for (Ref item : model.items) append(root, item, identity(), model.unit, 0);
            if (size == 0) throw invalid("Aucune géométrie imprimable");
            return Arrays.copyOf(output, size);
        }

        Model load(String name) throws IOException {
            Model cached = models.get(name);
            if (cached != null) return cached;
            byte[] data = entries.get(name);
            if (data == null) throw invalid("Référence vers un modèle absent : " + name);
            Model model = new Model();
            parseXml(data, new Handler(this, model));
            models.put(name, model);
            return model;
        }

        void append(String parent, Ref ref, double[] parentMatrix, double parentUnit, int depth) throws IOException {
            if (depth >= MAX_DEPTH || ++expandedCount > MAX_REFERENCES)
                throw invalid("Assemblage trop complexe");
            String name = ref.path == null ? parent : referencePath(ref.path);
            Model model = load(name);
            Object3D object = model.objects.get(ref.id);
            if (object == null) throw invalid("Objet référencé absent : " + ref.id);
            String key = name + "#" + ref.id;
            if (!stack.add(key)) throw invalid("Référence circulaire");
            double[] local = ref.matrix.clone();
            for (int i = 9; i < 12; i++) local[i] *= parentUnit;
            double[] matrix = compose(local, parentMatrix);
            try {
                if (!object.indices.isEmpty()) {
                    if (!object.components.isEmpty()) throw invalid("Objet avec maillage et composants");
                    if (size / 9 + object.indices.size() / 3 > MAX_TRIANGLES)
                        throw invalid("Assemblage supérieur à 100 000 triangles");
                    int needed = size + object.indices.size() * 3;
                    if (needed > output.length)
                        output = Arrays.copyOf(output, Math.min(MAX_TRIANGLES * 9, Math.max(needed, output.length * 2)));
                    boolean flip = determinant(matrix) < 0;
                    for (int i = 0; i < object.indices.size(); i += 3) {
                        for (int corner = 0; corner < 3; corner++) {
                            int offset = object.indices.get(i + (flip && corner != 0 ? 3 - corner : corner)) * 3;
                            if (offset < 0 || offset > object.vertices.size() - 3)
                                throw invalid("Indice de triangle invalide");
                            double x = object.vertices.get(offset) * model.unit;
                            double y = object.vertices.get(offset + 1) * model.unit;
                            double z = object.vertices.get(offset + 2) * model.unit;
                            for (int axis = 0; axis < 3; axis++) {
                                float v = (float)(x * matrix[axis] + y * matrix[3 + axis] +
                                    z * matrix[6 + axis] + matrix[9 + axis]);
                                if (!Float.isFinite(v)) throw invalid("Coordonnée transformée non finie");
                                output[size++] = v;
                            }
                        }
                    }
                } else if (object.components.isEmpty()) {
                    throw invalid("Objet sans géométrie");
                } else {
                    for (Ref component : object.components)
                        append(name, component, matrix, model.unit, depth + 1);
                }
            } finally { stack.remove(key); }
        }
    }

    // 3MF matrices are row vectors: [x y z 1] multiplied by a 4x3 matrix.
    private static double[] identity() {
        return new double[]{1,0,0, 0,1,0, 0,0,1, 0,0,0};
    }

    private static double[] compose(double[] child, double[] parent) {
        double[] out = new double[12];
        for (int row = 0; row < 4; row++)
            for (int col = 0; col < 3; col++)
                out[row * 3 + col] = child[row * 3] * parent[col] +
                    child[row * 3 + 1] * parent[3 + col] + child[row * 3 + 2] * parent[6 + col] +
                    (row == 3 ? parent[9 + col] : 0);
        return out;
    }

    private static double determinant(double[] m) {
        return m[0]*(m[4]*m[8]-m[5]*m[7]) - m[1]*(m[3]*m[8]-m[5]*m[6]) + m[2]*(m[3]*m[7]-m[4]*m[6]);
    }

    private static double[] transform(String value) throws SAXException {
        if (value == null) return identity();
        String[] parts = value.trim().split("\\s+");
        if (parts.length != 12) throw new SAXException("Transformation invalide");
        double[] matrix = new double[12];
        for (int i = 0; i < 12; i++) {
            matrix[i] = Double.parseDouble(parts[i]);
            if (!Double.isFinite(matrix[i])) throw new SAXException("Transformation non finie");
        }
        return matrix;
    }

    private static final class Handler extends SecureHandler {
        final Resolver resolver;
        final Model model;
        Object3D object;
        String objectId;
        int depth, objectDepth = -1, buildDepth = -1, meshDepth = -1;

        Handler(Resolver resolver, Model model) { this.resolver = resolver; this.model = model; }

        @Override public void startElement(String uri, String name, String qName, Attributes a) throws SAXException {
            if (++depth > MAX_DEPTH) throw new SAXException("XML trop imbriqué");
            if (!CORE.equals(uri)) return;
            switch (name) {
                case "model":
                    String unit = a.getValue("unit");
                    switch (unit == null ? "millimeter" : unit) {
                        case "micron": model.unit = .001; break;
                        case "millimeter": model.unit = 1; break;
                        case "centimeter": model.unit = 10; break;
                        case "inch": model.unit = 25.4; break;
                        case "foot": model.unit = 304.8; break;
                        case "meter": model.unit = 1000; break;
                        default: throw new SAXException("Unité inconnue");
                    }
                    break;
                case "object":
                    if (object != null || model.objects.size() >= MAX_REFERENCES)
                        throw new SAXException("Ressources trop complexes");
                    object = new Object3D(); objectId = required(a, "id"); objectDepth = depth; break;
                case "mesh": if (object != null) meshDepth = depth; break;
                case "build": buildDepth = depth; break;
                case "vertex":
                    if (object != null && meshDepth >= 0) {
                        if (++resolver.vertexCount > MAX_VERTICES) throw new SAXException("Trop de sommets");
                        for (String axis : new String[]{"x","y","z"}) {
                            float v = Float.parseFloat(required(a, axis));
                            if (!Float.isFinite(v)) throw new SAXException("Sommet non fini");
                            object.vertices.add(v);
                        }
                    }
                    break;
                case "triangle":
                    if (object != null && meshDepth >= 0) {
                        if (++resolver.indexCount > MAX_TRIANGLES) throw new SAXException("Trop de triangles");
                        for (String corner : new String[]{"v1","v2","v3"}) {
                            int index = Integer.parseInt(required(a, corner));
                            if (index < 0 || index >= object.vertices.size() / 3)
                                throw new SAXException("Indice de triangle invalide");
                            object.indices.add(index);
                        }
                    }
                    break;
                case "component":
                    if (object != null) object.components.add(reference(a));
                    break;
                case "item":
                    if (buildDepth >= 0) model.items.add(reference(a));
                    break;
            }
        }

        private Ref reference(Attributes a) throws SAXException {
            if (++resolver.referenceCount > MAX_REFERENCES) throw new SAXException("Trop de références");
            return new Ref(required(a, "objectid"), a.getValue(PRODUCTION, "path"), transform(a.getValue("transform")));
        }

        private String required(Attributes a, String name) throws SAXException {
            String value = a.getValue(name);
            if (value == null || value.isEmpty()) throw new SAXException("Attribut manquant : " + name);
            return value;
        }

        @Override public void endElement(String uri, String name, String qName) throws SAXException {
            if (CORE.equals(uri)) {
                if (depth == objectDepth && name.equals("object")) {
                    if (model.objects.put(objectId, object) != null) throw new SAXException("ID d'objet dupliqué");
                    object = null; objectDepth = -1;
                }
                if (depth == meshDepth && name.equals("mesh")) meshDepth = -1;
                if (depth == buildDepth && name.equals("build")) buildDepth = -1;
            }
            depth--;
        }
    }
}
