package com.fongmi.android.tv.db;

import android.content.Context;

import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;

import com.fongmi.android.tv.App;
import com.fongmi.android.tv.bean.Download;
import com.fongmi.android.tv.db.dao.DownloadDao;

/**
 * 独立的离线下载数据库，避免修改上游 AppDatabase 版本号引发合并冲突
 */
@Database(entities = {Download.class}, version = DownloadDatabase.VERSION, exportSchema = false)
public abstract class DownloadDatabase extends RoomDatabase {

    public static final int VERSION = 1;
    public static final String NAME = "download";

    private static volatile DownloadDatabase instance;

    public static synchronized DownloadDatabase get() {
        if (instance == null) instance = create(App.get());
        return instance;
    }

    private static DownloadDatabase create(Context context) {
        return Room.databaseBuilder(context, DownloadDatabase.class, NAME)
                .fallbackToDestructiveMigration(true)
                .allowMainThreadQueries()
                .build();
    }

    public abstract DownloadDao getDownloadDao();
}
