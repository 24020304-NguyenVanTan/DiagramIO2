package com.diagramio.domain.diagram;

import com.diagramio.domain.exception.ConflictException;
import com.diagramio.domain.exception.InvalidInputException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Áp dụng RFC 6902 JSON Patch lên {@link DiagramData}.
 * Thuần Java + Jackson (không phụ thuộc web framework hay DB).
 */
final class JsonPatch {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private JsonPatch() {
    }

    static DiagramData apply(DiagramData current, String patchJson) {
        if (current == null) {
            throw new InvalidInputException("Current diagram data is required");
        }
        if (patchJson == null || patchJson.isBlank()) {
            throw new InvalidInputException("patch must be a valid JSON array");
        }
        if (patchJson.getBytes(StandardCharsets.UTF_8).length > DiagramData.MAX_BYTES) {
            throw new InvalidInputException("patch must not exceed 2 MB");
        }

        JsonNode patchNode = readTree(patchJson, "patch must be a valid JSON array");
        if (!patchNode.isArray()) {
            throw new InvalidInputException("patch must be a JSON array of operations");
        }

        JsonNode document = readTree(current.json(), "Current diagram data is not valid JSON").deepCopy();
        for (int i = 0; i < patchNode.size(); i++) {
            JsonNode operation = patchNode.get(i);
            if (!operation.isObject()) {
                throw new InvalidInputException("patch[" + i + "] must be a JSON object");
            }
            document = applyOperation(document, operation, i);
        }

        try {
            return DiagramData.of(OBJECT_MAPPER.writeValueAsString(document));
        } catch (JsonProcessingException e) {
            throw new InvalidInputException("Failed to serialize patched diagram data");
        }
    }

    private static JsonNode applyOperation(JsonNode document, JsonNode operation, int index) {
        String op = requireTextField(operation, "op", index);
        String path = requireTextField(operation, "path", index);
        List<String> tokens = parsePointer(path, "patch[" + index + "].path");

        return switch (op) {
            case "add" -> {
                JsonNode value = requireValueField(operation, index);
                yield addAt(document, tokens, value.deepCopy(), index);
            }
            case "remove" -> removeAt(document, tokens, index);
            case "replace" -> {
                JsonNode value = requireValueField(operation, index);
                yield replaceAt(document, tokens, value.deepCopy(), index);
            }
            case "move" -> {
                String from = requireTextField(operation, "from", index);
                if (path.equals(from)) {
                    yield document;
                }
                if (path.startsWith(from + "/")) {
                    throw new InvalidInputException("patch[" + index + "]: cannot move a value into its own descendant");
                }
                List<String> fromTokens = parsePointer(from, "patch[" + index + "].from");
                JsonNode moved = getAt(document, fromTokens, index);
                JsonNode withoutSource = removeAt(document, fromTokens, index);
                yield addAt(withoutSource, tokens, moved.deepCopy(), index);
            }
            case "copy" -> {
                String from = requireTextField(operation, "from", index);
                List<String> fromTokens = parsePointer(from, "patch[" + index + "].from");
                JsonNode copied = getAt(document, fromTokens, index);
                yield addAt(document, tokens, copied.deepCopy(), index);
            }
            case "test" -> {
                JsonNode expected = requireValueField(operation, index);
                JsonNode actual = getAt(document, tokens, index);
                if (!actual.equals(expected)) {
                    throw new ConflictException("patch[" + index + "]: test operation failed at path " + path);
                }
                yield document;
            }
            default -> throw new InvalidInputException("patch[" + index + "]: unsupported op '" + op + "'");
        };
    }

    private static JsonNode addAt(JsonNode root, List<String> tokens, JsonNode value, int index) {
        if (tokens.isEmpty()) {
            return value;
        }
        JsonNode parent = navigateToParent(root, tokens, index);
        String key = tokens.get(tokens.size() - 1);

        if (parent instanceof ObjectNode obj) {
            obj.set(key, value);
            return root;
        }
        if (parent instanceof ArrayNode arr) {
            if ("-".equals(key)) {
                arr.add(value);
                return root;
            }
            int arrIndex = parseArrayIndex(key, index);
            if (arrIndex > arr.size()) {
                throw new InvalidInputException("patch[" + index + "]: array index out of bounds: " + key);
            }
            arr.insert(arrIndex, value);
            return root;
        }
        throw new InvalidInputException("patch[" + index + "]: target parent is not an object or array");
    }

    private static JsonNode removeAt(JsonNode root, List<String> tokens, int index) {
        if (tokens.isEmpty()) {
            throw new InvalidInputException("patch[" + index + "]: cannot remove root document");
        }
        JsonNode parent = navigateToParent(root, tokens, index);
        String key = tokens.get(tokens.size() - 1);

        if (parent instanceof ObjectNode obj) {
            if (!obj.has(key)) {
                throw new InvalidInputException("patch[" + index + "]: path does not exist: " + key);
            }
            obj.remove(key);
            return root;
        }
        if (parent instanceof ArrayNode arr) {
            int arrIndex = parseArrayIndex(key, index);
            if (arrIndex >= arr.size()) {
                throw new InvalidInputException("patch[" + index + "]: array index out of bounds: " + key);
            }
            arr.remove(arrIndex);
            return root;
        }
        throw new InvalidInputException("patch[" + index + "]: target parent is not an object or array");
    }

    private static JsonNode replaceAt(JsonNode root, List<String> tokens, JsonNode value, int index) {
        if (tokens.isEmpty()) {
            return value;
        }
        JsonNode parent = navigateToParent(root, tokens, index);
        String key = tokens.get(tokens.size() - 1);

        if (parent instanceof ObjectNode obj) {
            if (!obj.has(key)) {
                throw new InvalidInputException("patch[" + index + "]: path does not exist: " + key);
            }
            obj.set(key, value);
            return root;
        }
        if (parent instanceof ArrayNode arr) {
            int arrIndex = parseArrayIndex(key, index);
            if (arrIndex >= arr.size()) {
                throw new InvalidInputException("patch[" + index + "]: array index out of bounds: " + key);
            }
            arr.set(arrIndex, value);
            return root;
        }
        throw new InvalidInputException("patch[" + index + "]: target parent is not an object or array");
    }

    private static JsonNode getAt(JsonNode root, List<String> tokens, int index) {
        JsonNode current = root;
        for (String token : tokens) {
            if (current instanceof ObjectNode obj) {
                if (!obj.has(token)) {
                    throw new InvalidInputException("patch[" + index + "]: path does not exist: " + token);
                }
                current = obj.get(token);
            } else if (current instanceof ArrayNode arr) {
                int arrIndex = parseArrayIndex(token, index);
                if (arrIndex >= arr.size()) {
                    throw new InvalidInputException("patch[" + index + "]: array index out of bounds: " + token);
                }
                current = arr.get(arrIndex);
            } else {
                throw new InvalidInputException("patch[" + index + "]: cannot traverse non-container value");
            }
        }
        return current;
    }

    private static JsonNode navigateToParent(JsonNode root, List<String> tokens, int index) {
        JsonNode current = root;
        for (int i = 0; i < tokens.size() - 1; i++) {
            String token = tokens.get(i);
            if (current instanceof ObjectNode obj) {
                if (!obj.has(token)) {
                    throw new InvalidInputException("patch[" + index + "]: parent path does not exist: " + token);
                }
                current = obj.get(token);
            } else if (current instanceof ArrayNode arr) {
                int arrIndex = parseArrayIndex(token, index);
                if (arrIndex >= arr.size()) {
                    throw new InvalidInputException("patch[" + index + "]: array index out of bounds: " + token);
                }
                current = arr.get(arrIndex);
            } else {
                throw new InvalidInputException("patch[" + index + "]: parent is not an object or array");
            }
        }
        return current;
    }

    private static List<String> parsePointer(String pointer, String fieldName) {
        if (pointer.isEmpty()) {
            return List.of();
        }
        if (!pointer.startsWith("/")) {
            throw new InvalidInputException(fieldName + " must start with '/'");
        }
        String[] raw = pointer.substring(1).split("/", -1);
        List<String> tokens = new ArrayList<>(raw.length);
        for (String segment : raw) {
            tokens.add(unescape(segment, fieldName));
        }
        return tokens;
    }

    private static String unescape(String segment, String fieldName) {
        StringBuilder sb = new StringBuilder(segment.length());
        for (int i = 0; i < segment.length(); i++) {
            char c = segment.charAt(i);
            if (c == '~') {
                if (i + 1 >= segment.length()) {
                    throw new InvalidInputException(fieldName + " contains invalid escape sequence");
                }
                char next = segment.charAt(++i);
                if (next == '0') {
                    sb.append('~');
                } else if (next == '1') {
                    sb.append('/');
                } else {
                    throw new InvalidInputException(fieldName + " contains invalid escape sequence '~" + next + "'");
                }
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static int parseArrayIndex(String token, int opIndex) {
        if ("0".equals(token)) {
            return 0;
        }
        if (token.isEmpty() || token.startsWith("0")) {
            throw new InvalidInputException("patch[" + opIndex + "]: invalid array index '" + token + "'");
        }
        for (int i = 0; i < token.length(); i++) {
            char c = token.charAt(i);
            if (c < '0' || c > '9') {
                throw new InvalidInputException("patch[" + opIndex + "]: invalid array index '" + token + "'");
            }
        }
        try {
            return Integer.parseInt(token);
        } catch (NumberFormatException e) {
            throw new InvalidInputException("patch[" + opIndex + "]: invalid array index '" + token + "'");
        }
    }

    private static String requireTextField(JsonNode operation, String field, int index) {
        JsonNode node = operation.get(field);
        if (node == null || !node.isTextual()) {
            throw new InvalidInputException("patch[" + index + "]." + field + " must be a string");
        }
        return node.asText();
    }

    private static JsonNode requireValueField(JsonNode operation, int index) {
        if (!operation.has("value")) {
            throw new InvalidInputException("patch[" + index + "].value is required");
        }
        return operation.get("value");
    }

    private static JsonNode readTree(String json, String errorMessage) {
        try {
            JsonNode node = OBJECT_MAPPER.readTree(json);
            if (node == null) {
                throw new InvalidInputException(errorMessage);
            }
            return node;
        } catch (JsonProcessingException e) {
            throw new InvalidInputException(errorMessage);
        }
    }
}
