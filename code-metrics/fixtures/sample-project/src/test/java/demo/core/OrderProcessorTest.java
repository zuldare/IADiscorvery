package demo.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

class OrderProcessorTest {

    private final OrderProcessor processor = new OrderProcessor();

    @Test
    void simpleReturnsOne() {
        assertEquals(1, processor.simple());
    }

    @Test
    void classifyFirstBranch() {
        assertEquals("a", processor.classify(1, 0, 0, 0, 0, 0));
    }

    @Test
    void nestedSumsCells() {
        assertEquals(6, processor.nested(List.of(List.of(1, 2), List.of(3))));
    }
}
