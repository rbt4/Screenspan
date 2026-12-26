package com.rbt4.screenspan;

/** Projective mapping helpers for a unit square and an arbitrary quadrilateral. */
public final class Homography {
    private Homography() {}

    /**
     * Returns the inverse homography that maps output coordinates into unit-square coordinates.
     * Quad order: top-left, top-right, bottom-right, bottom-left.
     * Returned array is column-major for OpenGL mat3.
     */
    public static float[] inverseForQuad(float[] q) {
        if (q == null || q.length != 8) {
            throw new IllegalArgumentException("quad must contain 8 floats");
        }

        double x0 = q[0], y0 = q[1];
        double x1 = q[2], y1 = q[3];
        double x2 = q[4], y2 = q[5];
        double x3 = q[6], y3 = q[7];

        double dx1 = x1 - x2;
        double dx2 = x3 - x2;
        double dx3 = x0 - x1 + x2 - x3;
        double dy1 = y1 - y2;
        double dy2 = y3 - y2;
        double dy3 = y0 - y1 + y2 - y3;

        double a, b, c, d, e, f, g, h;
        if (Math.abs(dx3) < 1e-9 && Math.abs(dy3) < 1e-9) {
            a = x1 - x0;
            b = x3 - x0;
            c = x0;
            d = y1 - y0;
            e = y3 - y0;
            f = y0;
            g = 0.0;
            h = 0.0;
        } else {
            double det = dx1 * dy2 - dx2 * dy1;
            if (Math.abs(det) < 1e-10) {
                throw new IllegalArgumentException("degenerate quadrilateral");
            }
            g = (dx3 * dy2 - dx2 * dy3) / det;
            h = (dx1 * dy3 - dx3 * dy1) / det;
            a = x1 - x0 + g * x1;
            b = x3 - x0 + h * x3;
            c = x0;
            d = y1 - y0 + g * y1;
            e = y3 - y0 + h * y3;
            f = y0;
        }

        double[] squareToQuad = {
                a, b, c,
                d, e, f,
                g, h, 1.0
        };
        double[] inverse = invert3(squareToQuad);

        // Convert row-major Java representation into OpenGL column-major layout.
        return new float[] {
                (float) inverse[0], (float) inverse[3], (float) inverse[6],
                (float) inverse[1], (float) inverse[4], (float) inverse[7],
                (float) inverse[2], (float) inverse[5], (float) inverse[8]
        };
    }

    private static double[] invert3(double[] m) {
        double a = m[0], b = m[1], c = m[2];
        double d = m[3], e = m[4], f = m[5];
        double g = m[6], h = m[7], i = m[8];

        double A = e * i - f * h;
        double B = -(d * i - f * g);
        double C = d * h - e * g;
        double D = -(b * i - c * h);
        double E = a * i - c * g;
        double F = -(a * h - b * g);
        double G = b * f - c * e;
        double H = -(a * f - c * d);
        double I = a * e - b * d;

        double det = a * A + b * B + c * C;
        if (Math.abs(det) < 1e-12) {
            throw new IllegalArgumentException("homography is not invertible");
        }
        double inv = 1.0 / det;
        return new double[] {
                A * inv, D * inv, G * inv,
                B * inv, E * inv, H * inv,
                C * inv, F * inv, I * inv
        };
    }
}
