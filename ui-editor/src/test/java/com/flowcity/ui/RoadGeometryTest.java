package com.flowcity.ui;

import com.flowcity.contract.Point;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RoadGeometryTest {

    @Test void offsetShiftsRightAndPreservesLength() {
        float[][] p = FlowCityScreen.offsetPoly(List.of(new Point(0, 0), new Point(100, 0)), 5f);
        assertEquals(-5f, p[1][0], 1e-3);
        assertEquals(-5f, p[1][1], 1e-3);
        assertEquals(100f, Math.hypot(p[0][1] - p[0][0], p[1][1] - p[1][0]), 1e-3);
    }

    @Test void zeroOffsetIsIdentity() {
        float[][] p = FlowCityScreen.offsetPoly(List.of(new Point(1, 2), new Point(3, 4)), 0f);
        assertEquals(1f, p[0][0], 1e-4); assertEquals(4f, p[1][1], 1e-4);
    }

    @Test void chaikinKeepsEndpointsAndAddsPoints() {
        List<Point> in = List.of(new Point(0, 0), new Point(50, 100), new Point(100, 0));
        List<Point> out = FlowCityScreen.chaikin(in, 2);
        assertTrue(out.size() > in.size());
        assertEquals(0, out.get(0).x(), 1e-6); assertEquals(0, out.get(0).y(), 1e-6);
        assertEquals(100, out.get(out.size() - 1).x(), 1e-6);
    }
}
