package com.fongmi.android.tv.db.dao;

import androidx.room.Dao;
import androidx.room.Query;

import com.fongmi.android.tv.bean.Download;

import java.util.List;

/**
 * 离线下载任务 DAO
 */
@Dao
public abstract class DownloadDao extends BaseDao<Download> {

    @Query("SELECT * FROM Download ORDER BY createTime DESC")
    public abstract List<Download> findAll();

    @Query("SELECT * FROM Download WHERE id = :id LIMIT 1")
    public abstract Download find(String id);

    @Query("UPDATE Download SET status = :status, error = :error WHERE id = :id")
    public abstract void updateStatus(String id, int status, String error);

    @Query("UPDATE Download SET status = :status, progress = :progress, downloadedSize = :downloadedSize, totalSize = :totalSize, error = '' WHERE id = :id")
    public abstract void updateProgress(String id, int status, int progress, long downloadedSize, long totalSize);

    @Query("UPDATE Download SET status = :status WHERE status = :fromStatus")
    public abstract void resetStatus(int fromStatus, int status);

    @Query("DELETE FROM Download WHERE id = :id")
    public abstract void delete(String id);

    @Query("DELETE FROM Download")
    public abstract void clear();
}
