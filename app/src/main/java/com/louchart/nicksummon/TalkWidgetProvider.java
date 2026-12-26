package com.louchart.nicksummon;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

/**
 * v1.3 main route: the "Talk to Nick" widget.
 *
 * Louis tested the v1.2 wake-word ears on 2026-12-25 and the
 * recognizer beeping annoyed him, plus battery worry. His
 * pivot: "just a lockscreen button so when i press it i can
 * talk to you while locked."
 *
 * The widget goes on the home screen, and on the lock screen
 * through Samsung Good Lock / LockStar (same placement route
 * as Direct Remote's proven 2x2 voice widget).
 *
 * The tap is a BROADCAST PendingIntent to TalkWidgetReceiver,
 * not an activity PendingIntent. That is the proven Direct
 * Remote pattern: broadcast taps from the lock screen do not
 * demand unlock the way activity taps do. We show no screen
 * of our own; the receiver runs the VoiceOpener chain.
 */
public class TalkWidgetProvider extends AppWidgetProvider {

    @Override
    public void onUpdate(Context context, AppWidgetManager manager,
                         int[] appWidgetIds) {
        for (int id : appWidgetIds) {
            manager.updateAppWidget(id, buildViews(context));
        }
    }

    static RemoteViews buildViews(Context context) {
        RemoteViews views = new RemoteViews(
                context.getPackageName(), R.layout.widget_talk);
        Intent tap = new Intent(context, TalkWidgetReceiver.class)
                .setAction(TalkWidgetReceiver.ACTION_TALK);
        // Explicit component + our own PendingIntent: the
        // receiver can stay exported=false; Android sends this
        // with our identity even though the launcher/LockStar
        // host delivers the tap.
        PendingIntent pending = PendingIntent.getBroadcast(
                context, 0, tap,
                PendingIntent.FLAG_UPDATE_CURRENT
                        | PendingIntent.FLAG_IMMUTABLE);
        views.setOnClickPendingIntent(R.id.widget_root, pending);
        return views;
    }
}
