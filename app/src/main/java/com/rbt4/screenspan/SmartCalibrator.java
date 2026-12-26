package com.rbt4.screenspan;

import android.graphics.Bitmap;
import android.graphics.PointF;

import org.opencv.android.OpenCVLoader;
import org.opencv.android.Utils;
import org.opencv.core.Core;
import org.opencv.core.Mat;
import org.opencv.core.MatOfPoint;
import org.opencv.core.MatOfPoint2f;
import org.opencv.core.Point;
import org.opencv.core.Rect;
import org.opencv.core.RotatedRect;
import org.opencv.core.Scalar;
import org.opencv.core.Size;
import org.opencv.imgproc.Imgproc;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * Structured-light style calibration from one phone photo.
 * The projector supplies four high-saturation fiducials. OpenCV finds those fiducials,
 * estimates camera-to-projector homography, then ranks physical screen quadrilaterals.
 */
public final class SmartCalibrator {
    private static final Point[] MARKER_UV = {
            new Point(0.06, 0.06), new Point(0.94, 0.06),
            new Point(0.94, 0.94), new Point(0.06, 0.94)
    };

    public static final class Result {
        public final boolean markersFound;
        public final boolean screenFound;
        public final float confidence;
        public final float[] projectorQuad;
        public final PointF[] screenCorners;
        public final PointF[] markerCenters;
        public final String message;

        Result(boolean markersFound, boolean screenFound, float confidence,
               float[] projectorQuad, PointF[] screenCorners, PointF[] markerCenters, String message) {
            this.markersFound = markersFound;
            this.screenFound = screenFound;
            this.confidence = confidence;
            this.projectorQuad = projectorQuad;
            this.screenCorners = screenCorners;
            this.markerCenters = markerCenters;
            this.message = message;
        }
    }

    private SmartCalibrator() {}

    public static Result analyze(Bitmap original) {
        if (original == null) return failure("No photo was captured.");
        if (!OpenCVLoader.initLocal()) return failure("OpenCV could not initialize on this phone.");

        Bitmap bitmap = scale(original, 1800);
        Mat rgba = new Mat();
        Utils.bitmapToMat(bitmap, rgba);
        Mat rgb = new Mat();
        Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB);
        Mat hsv = new Mat();
        Imgproc.cvtColor(rgb, hsv, Imgproc.COLOR_RGB2HSV);

        Point[] markers = new Point[4];
        markers[0] = colorCenter(hsv, ColorTarget.MAGENTA, 0, bitmap.getWidth(), bitmap.getHeight());
        markers[1] = colorCenter(hsv, ColorTarget.CYAN, 1, bitmap.getWidth(), bitmap.getHeight());
        markers[2] = colorCenter(hsv, ColorTarget.YELLOW, 2, bitmap.getWidth(), bitmap.getHeight());
        markers[3] = colorCenter(hsv, ColorTarget.GREEN, 3, bitmap.getWidth(), bitmap.getHeight());

        PointF[] markerF = points(markers);
        for (Point marker : markers) {
            if (marker == null) {
                release(rgba, rgb, hsv);
                return new Result(false, false, 0f, null, null, markerF,
                        "Could not see all four coloured beam markers. Include the entire projection and reduce room light.");
            }
        }

        Mat cameraToProjector = Imgproc.getPerspectiveTransform(
                new MatOfPoint2f(markers), new MatOfPoint2f(MARKER_UV));

        Candidate best = findScreenCandidate(rgb, markers, cameraToProjector);
        if (best == null) {
            release(rgba, rgb, hsv, cameraToProjector);
            return new Result(true, false, 0.38f, null, null, markerF,
                    "Beam detected. Screen edge was uncertain; tap the four screen corners once.");
        }

        float[] quad = transformToProjector(best.corners, cameraToProjector);
        float confidence = (float) Math.max(0.45, Math.min(0.97, best.score));
        PointF[] corners = points(best.corners);
        release(rgba, rgb, hsv, cameraToProjector);
        return new Result(true, true, confidence, quad, corners, markerF,
                confidence >= 0.72f
                        ? "Screen detected automatically. Confirm the outline."
                        : "Likely screen detected. Check the outline before applying.");
    }

    public static float[] mapManualScreenCorners(PointF[] screenCorners, PointF[] markerCenters) {
        if (screenCorners == null || screenCorners.length != 4 || markerCenters == null || markerCenters.length != 4) {
            throw new IllegalArgumentException("Four screen corners and four markers are required");
        }
        Point[] markers = new Point[4];
        Point[] screen = new Point[4];
        for (int i = 0; i < 4; i++) {
            if (markerCenters[i] == null || screenCorners[i] == null) throw new IllegalArgumentException("Missing corner");
            markers[i] = new Point(markerCenters[i].x, markerCenters[i].y);
            screen[i] = new Point(screenCorners[i].x, screenCorners[i].y);
        }
        Mat h = Imgproc.getPerspectiveTransform(new MatOfPoint2f(markers), new MatOfPoint2f(MARKER_UV));
        float[] result = transformToProjector(screen, h);
        h.release();
        return result;
    }

    private static Candidate findScreenCandidate(Mat rgb, Point[] markers, Mat cameraToProjector) {
        Mat gray = new Mat();
        Imgproc.cvtColor(rgb, gray, Imgproc.COLOR_RGB2GRAY);
        Imgproc.GaussianBlur(gray, gray, new Size(5, 5), 0);
        Mat edges = new Mat();
        Imgproc.Canny(gray, edges, 45, 145);
        Mat kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, new Size(7, 7));
        Imgproc.morphologyEx(edges, edges, Imgproc.MORPH_CLOSE, kernel);

        List<MatOfPoint> contours = new ArrayList<>();
        Imgproc.findContours(edges, contours, new Mat(), Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE);
        double imageArea = rgb.cols() * (double) rgb.rows();
        double beamArea = Math.max(1.0, polygonArea(markers));
        MatOfPoint beam = new MatOfPoint(markers);
        Point beamCenter = center(markers);
        double beamRadius = Math.max(1.0, Math.sqrt(beamArea));

        List<Candidate> candidates = new ArrayList<>();
        for (MatOfPoint contour : contours) {
            double area = Math.abs(Imgproc.contourArea(contour));
            if (area < imageArea * 0.035 || area > imageArea * 0.90) continue;
            MatOfPoint2f c2 = new MatOfPoint2f(contour.toArray());
            double perimeter = Imgproc.arcLength(c2, true);
            MatOfPoint2f approx = new MatOfPoint2f();
            Imgproc.approxPolyDP(c2, approx, Math.max(8.0, perimeter * 0.018), true);
            Point[] raw = approx.toArray();
            c2.release();
            approx.release();
            if (raw.length != 4) continue;
            MatOfPoint rawPoly = new MatOfPoint(raw);
            if (!Imgproc.isContourConvex(rawPoly)) { rawPoly.release(); continue; }
            rawPoly.release();

            Point[] ordered = order(raw);
            Point candidateCenter = center(ordered);
            if (Imgproc.pointPolygonTest(new MatOfPoint2f(markers), candidateCenter, false) < 0) continue;

            double ratio = area / beamArea;
            if (ratio < 0.07 || ratio > 0.88) continue;
            double centerScore = 1.0 - Math.min(1.0, distance(candidateCenter, beamCenter) / (beamRadius * 0.48));
            RotatedRect box = Imgproc.minAreaRect(new MatOfPoint2f(ordered));
            double boxArea = Math.max(1.0, box.size.area());
            double rectangularity = Math.min(1.0, area / boxArea);
            double opposite = oppositeSideScore(ordered);
            double edgeStrength = borderContrast(gray, ordered);
            double sizePreference = 1.0 - Math.min(1.0, Math.abs(ratio - 0.38) / 0.38);
            double score = 0.24 * rectangularity + 0.18 * opposite + 0.18 * centerScore
                    + 0.22 * edgeStrength + 0.18 * sizePreference;
            candidates.add(new Candidate(ordered, score));
        }

        gray.release(); edges.release(); kernel.release(); beam.release();
        return candidates.stream().max(Comparator.comparingDouble(c -> c.score)).orElse(null);
    }

    private static double borderContrast(Mat gray, Point[] quad) {
        Rect r = Imgproc.boundingRect(new MatOfPoint(quad));
        r.x = Math.max(0, r.x); r.y = Math.max(0, r.y);
        r.width = Math.min(gray.cols() - r.x, r.width);
        r.height = Math.min(gray.rows() - r.y, r.height);
        if (r.width < 20 || r.height < 20) return 0;
        Mat roi = gray.submat(r);
        Mat localEdges = new Mat();
        Imgproc.Canny(roi, localEdges, 50, 150);
        double edgePixels = Core.countNonZero(localEdges);
        double expectedPerimeter = Math.max(1.0, 2.0 * (r.width + r.height));
        localEdges.release(); roi.release();
        return Math.min(1.0, edgePixels / (expectedPerimeter * 3.5));
    }

    private enum ColorTarget { MAGENTA, CYAN, YELLOW, GREEN }

    private static Point colorCenter(Mat hsv, ColorTarget target, int quadrant, int width, int height) {
        Mat mask = new Mat();
        switch (target) {
            case MAGENTA -> {
                Mat a = new Mat(), b = new Mat();
                Core.inRange(hsv, new Scalar(135, 95, 95), new Scalar(179, 255, 255), a);
                Core.inRange(hsv, new Scalar(0, 125, 110), new Scalar(6, 255, 255), b);
                Core.bitwise_or(a, b, mask); a.release(); b.release();
            }
            case CYAN -> Core.inRange(hsv, new Scalar(78, 85, 90), new Scalar(105, 255, 255), mask);
            case YELLOW -> Core.inRange(hsv, new Scalar(18, 105, 110), new Scalar(42, 255, 255), mask);
            case GREEN -> Core.inRange(hsv, new Scalar(42, 85, 85), new Scalar(82, 255, 255), mask);
        }
        Mat kernel = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, new Size(9, 9));
        Imgproc.morphologyEx(mask, mask, Imgproc.MORPH_OPEN, kernel);
        Imgproc.morphologyEx(mask, mask, Imgproc.MORPH_CLOSE, kernel);
        List<MatOfPoint> contours = new ArrayList<>();
        Imgproc.findContours(mask, contours, new Mat(), Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE);
        kernel.release(); mask.release();

        Point expected = switch (quadrant) {
            case 0 -> new Point(width * 0.20, height * 0.20);
            case 1 -> new Point(width * 0.80, height * 0.20);
            case 2 -> new Point(width * 0.80, height * 0.80);
            default -> new Point(width * 0.20, height * 0.80);
        };
        Point best = null;
        double bestScore = 0;
        for (MatOfPoint contour : contours) {
            double area = Imgproc.contourArea(contour);
            if (area < width * height * 0.00008) continue;
            org.opencv.imgproc.Moments m = Imgproc.moments(contour);
            if (Math.abs(m.m00) < 1e-6) continue;
            Point center = new Point(m.m10 / m.m00, m.m01 / m.m00);
            double proximity = 1.0 / (1.0 + distance(center, expected) / Math.max(width, height));
            double score = area * proximity * proximity;
            if (score > bestScore) { bestScore = score; best = center; }
        }
        return best;
    }

    private static float[] transformToProjector(Point[] points, Mat h) {
        MatOfPoint2f src = new MatOfPoint2f(points);
        MatOfPoint2f dst = new MatOfPoint2f();
        Core.perspectiveTransform(src, dst, h);
        Point[] mapped = dst.toArray();
        float[] result = new float[8];
        for (int i = 0; i < 4; i++) {
            result[i * 2] = clamp((float) mapped[i].x, -0.25f, 1.25f);
            result[i * 2 + 1] = clamp((float) mapped[i].y, -0.25f, 1.25f);
        }
        Homography.inverseForQuad(result);
        src.release(); dst.release();
        return result;
    }

    private static Point[] order(Point[] p) {
        Point[] ordered = new Point[4];
        Arrays.sort(p, Comparator.comparingDouble(a -> a.y));
        Point[] top = {p[0], p[1]}; Point[] bottom = {p[2], p[3]};
        Arrays.sort(top, Comparator.comparingDouble(a -> a.x));
        Arrays.sort(bottom, Comparator.comparingDouble(a -> a.x));
        ordered[0] = top[0]; ordered[1] = top[1]; ordered[2] = bottom[1]; ordered[3] = bottom[0];
        return ordered;
    }

    private static Point center(Point[] p) {
        double x = 0, y = 0;
        for (Point value : p) { x += value.x; y += value.y; }
        return new Point(x / p.length, y / p.length);
    }

    private static double polygonArea(Point[] p) {
        double sum = 0;
        for (int i = 0; i < p.length; i++) {
            Point a = p[i], b = p[(i + 1) % p.length];
            sum += a.x * b.y - a.y * b.x;
        }
        return Math.abs(sum) * 0.5;
    }

    private static double oppositeSideScore(Point[] p) {
        double top = distance(p[0], p[1]), bottom = distance(p[3], p[2]);
        double left = distance(p[0], p[3]), right = distance(p[1], p[2]);
        double horizontal = Math.min(top, bottom) / Math.max(1.0, Math.max(top, bottom));
        double vertical = Math.min(left, right) / Math.max(1.0, Math.max(left, right));
        return (horizontal + vertical) * 0.5;
    }

    private static double distance(Point a, Point b) {
        return Math.hypot(a.x - b.x, a.y - b.y);
    }

    private static PointF[] points(Point[] points) {
        PointF[] result = new PointF[4];
        for (int i = 0; i < 4; i++) if (points[i] != null) result[i] = new PointF((float) points[i].x, (float) points[i].y);
        return result;
    }

    private static Bitmap scale(Bitmap source, int maxDimension) {
        int max = Math.max(source.getWidth(), source.getHeight());
        if (max <= maxDimension) return source;
        float factor = maxDimension / (float) max;
        return Bitmap.createScaledBitmap(source, Math.round(source.getWidth() * factor),
                Math.round(source.getHeight() * factor), true);
    }

    private static Result failure(String message) {
        return new Result(false, false, 0f, null, null, new PointF[4], message);
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static void release(Mat... mats) {
        for (Mat mat : mats) if (mat != null) mat.release();
    }

    private static final class Candidate {
        final Point[] corners;
        final double score;
        Candidate(Point[] corners, double score) {
            this.corners = corners;
            this.score = score;
        }
    }
}
