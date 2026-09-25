import re

with open('src/test/java/dev/biocapture/api/FingerprintApiTest.java', 'r') as f:
    content = f.read()

# Replace WSQ and PNG constants
content = re.sub(
    r'private static final String REQUESTS = readRequests\(\);\s*private static final String WSQ = capture\([^)]+\);\s*private static final String PNG = capture\([^)]+\);',
    'private static final String WSQ = readBase64("/fixtures/probe.wsq");\n    private static final String PNG = readBase64("/fixtures/face.png");',
    content
)

# Replace the readRequests and capture methods with readBase64
read_base64_method = '''
    private static String readBase64(String path) {
        try (var stream = FingerprintApiTest.class.getResourceAsStream(path)) {
            if (stream == null) {
                throw new IllegalStateException("Fixture não encontrada: " + path);
            }
            return Base64.getEncoder().encodeToString(stream.readAllBytes());
        } catch (IOException exception) {
            throw new IllegalStateException("Não foi possível ler a fixture", exception);
        }
    }
'''

content = re.sub(
    r'private static String capture\(.*?readRequests\(\).*?\}',
    read_base64_method.strip() + '\n',
    content,
    flags=re.DOTALL
)

with open('src/test/java/dev/biocapture/api/FingerprintApiTest.java', 'w') as f:
    f.write(content)
