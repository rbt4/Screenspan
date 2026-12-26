package com.rbt4.screenspan;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class HomographyTest {
    @Test public void identityQuadProducesIdentityInverse() {
        float[] h = Homography.inverseForQuad(new float[] {0,0, 1,0, 1,1, 0,1});
        assertEquals(1f, h[0], 0.0001f);
        assertEquals(1f, h[4], 0.0001f);
        assertEquals(1f, h[8], 0.0001f);
        assertEquals(0f, h[1], 0.0001f);
        assertEquals(0f, h[2], 0.0001f);
        assertEquals(0f, h[3], 0.0001f);
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsDegenerateQuad() {
        Homography.inverseForQuad(new float[] {0,0, 0,0, 0,0, 0,0});
    }
}
