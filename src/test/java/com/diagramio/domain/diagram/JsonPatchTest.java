package com.diagramio.domain.diagram;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.diagramio.domain.exception.ConflictException;
import com.diagramio.domain.exception.InvalidInputException;
import org.junit.jupiter.api.Test;

class JsonPatchTest {

    @Test
    void addReplaceRemoveMoveCopyAndTestWork() {
        DiagramData start = DiagramData.fromStorage("{\"nodes\":[{\"id\":\"n1\",\"label\":\"A\"}],\"edges\":[]}");
        String patch = """
                [
                  {"op":"test","path":"/nodes/0/label","value":"A"},
                  {"op":"add","path":"/nodes/-","value":{"id":"n2","label":"B"}},
                  {"op":"replace","path":"/nodes/0/label","value":"User"},
                  {"op":"copy","path":"/edges/-","from":"/nodes/1"},
                  {"op":"move","path":"/meta","from":"/edges/0"},
                  {"op":"remove","path":"/nodes/1"}
                ]
                """;

        DiagramData result = start.applyPatch(patch);

        assertThat(result.json())
                .contains("\"label\":\"User\"")
                .contains("\"meta\":{\"id\":\"n2\",\"label\":\"B\"}")
                .contains("\"edges\":[]")
                .doesNotContain("\"nodes\":[{\"id\":\"n1\",\"label\":\"A\"}]");
    }

    @Test
    void supportsJsonPointerEscaping() {
        DiagramData start = DiagramData.EMPTY;
        String patch = """
                [
                  {"op":"add","path":"/meta","value":{}},
                  {"op":"add","path":"/meta/a~1b","value":1},
                  {"op":"add","path":"/meta/m~0n","value":2}
                ]
                """;

        DiagramData result = start.applyPatch(patch);

        assertThat(result.json()).contains("\"a/b\":1").contains("\"m~n\":2");
    }

    @Test
    void emptyPatchIsNoOp() {
        DiagramData start = DiagramData.fromStorage("{\"nodes\":[{\"id\":\"n1\"}],\"edges\":[]}");

        DiagramData result = start.applyPatch("[]");

        assertThat(result.json()).isEqualTo("{\"nodes\":[{\"id\":\"n1\"}],\"edges\":[]}");
    }

    @Test
    void testOperationMismatchThrowsConflict() {
        DiagramData start = DiagramData.fromStorage("{\"nodes\":[{\"id\":\"n1\",\"label\":\"A\"}],\"edges\":[]}");
        String patch = "[{\"op\":\"test\",\"path\":\"/nodes/0/label\",\"value\":\"B\"}]";

        assertThatThrownBy(() -> start.applyPatch(patch))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void rejectsInvalidSchemaAfterPatch() {
        DiagramData start = DiagramData.EMPTY;

        assertThatThrownBy(() -> start.applyPatch("[{\"op\":\"remove\",\"path\":\"/nodes\"}]"))
                .isInstanceOf(InvalidInputException.class)
                .hasMessageStartingWith("data must be");
    }

    @Test
    void rejectsInvalidOperationsAndPointers() {
        DiagramData start = DiagramData.EMPTY;
        for (String bad : new String[] {
                "not json",
                "{}",
                "[\"bad\"]",
                "[{\"op\":\"unknown\",\"path\":\"/nodes\"}]",
                "[{\"op\":\"add\",\"path\":\"nodes/-\",\"value\":1}]",
                "[{\"op\":\"remove\",\"path\":\"/nodes/0\"}]",
                "[{\"op\":\"replace\",\"path\":\"/missing\",\"value\":1}]",
                "[{\"op\":\"add\",\"path\":\"/nodes/01\",\"value\":1}]",
                "[{\"op\":\"move\",\"path\":\"/nodes/sub\",\"from\":\"/nodes\"}]"
        }) {
            assertThatThrownBy(() -> start.applyPatch(bad))
                    .as(bad)
                    .isInstanceOf(InvalidInputException.class);
        }
    }

    @Test
    void rejectsPatchExceedingTwoMegabytes() {
        String padding = "x".repeat(DiagramData.MAX_BYTES);
        String patch = "[{\"op\":\"add\",\"path\":\"/pad\",\"value\":\"" + padding + "\"}]";

        assertThatThrownBy(() -> DiagramData.EMPTY.applyPatch(patch))
                .isInstanceOf(InvalidInputException.class)
                .hasMessage("patch must not exceed 2 MB");
    }
}
