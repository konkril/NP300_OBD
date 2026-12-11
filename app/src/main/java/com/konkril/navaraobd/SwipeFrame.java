package com.konkril.navaraobd;

import android.content.Context;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.widget.FrameLayout;

/** Contenedor de páginas que se cambian deslizando a la izquierda o a la derecha. */
public class SwipeFrame extends FrameLayout {
    public interface OnSwipe { void swipe(int dir); }   // +1 = siguiente, -1 = anterior

    private final GestureDetector gd;

    public SwipeFrame(Context c, OnSwipe cb) {
        super(c);
        final float min = 80 * c.getResources().getDisplayMetrics().density;
        gd = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }

            @Override public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                if (a == null || b == null) return false;
                float dx = b.getX() - a.getX(), dy = b.getY() - a.getY();
                if (Math.abs(dx) > min && Math.abs(dx) > Math.abs(dy) * 1.5f) {
                    cb.swipe(dx < 0 ? 1 : -1);
                    return true;
                }
                return false;
            }
        });
    }

    @Override public boolean dispatchTouchEvent(MotionEvent ev) {
        gd.onTouchEvent(ev);                 // mira el gesto sin quitarle el toque a botones ni listas
        super.dispatchTouchEvent(ev);
        return true;
    }
}
