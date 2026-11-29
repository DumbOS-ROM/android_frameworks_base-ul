/*
 * Copyright (C) 2014 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.systemui.recents;

import android.annotation.Nullable;
import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.RemoteException;
import android.os.UserHandle;
import android.util.Log;

import com.android.systemui.dagger.SysUISingleton;
import com.android.systemui.shared.recents.IOverviewProxy;
import com.android.systemui.statusbar.phone.CentralSurfaces;

import java.util.Optional;

import javax.inject.Inject;

import dagger.Lazy;

/**
 * An implementation of the Recents interface which launches DumbOS RecentsActivity
 * directly with zero IPC round-trip latency and falls back to OverviewProxyService.
 */
@SysUISingleton
public class OverviewProxyRecentsImpl implements RecentsImplementation {

    private final static String TAG = "OverviewProxyRecentsImpl";
    @Nullable
    private final Lazy<Optional<CentralSurfaces>> mCentralSurfacesOptionalLazy;

    private Context mContext;
    private Handler mHandler;
    private final OverviewProxyService mOverviewProxyService;

    @SuppressWarnings("OptionalUsedAsFieldOrParameterType")
    @Inject
    public OverviewProxyRecentsImpl(Lazy<Optional<CentralSurfaces>> centralSurfacesOptionalLazy,
            OverviewProxyService overviewProxyService) {
        mCentralSurfacesOptionalLazy = centralSurfacesOptionalLazy;
        mOverviewProxyService = overviewProxyService;
    }

    @Override
    public void onStart(Context context) {
        mContext = context;
        mHandler = new Handler();
    }

    @Override
    public void showRecentApps(boolean triggeredFromAltTab) {
        if (launchDumbOsRecents("com.dumbos.launcher.ACTION_SHOW_RECENTS")) {
            return;
        }
        IOverviewProxy overviewProxy = mOverviewProxyService.getProxy();
        if (overviewProxy != null) {
            try {
                overviewProxy.onOverviewShown(triggeredFromAltTab);
            } catch (RemoteException e) {
                Log.e(TAG, "Failed to send overview show event to launcher.", e);
            }
        }
    }

    @Override
    public void hideRecentApps(boolean triggeredFromAltTab, boolean triggeredFromHomeKey) {
        IOverviewProxy overviewProxy = mOverviewProxyService.getProxy();
        if (overviewProxy != null) {
            try {
                overviewProxy.onOverviewHidden(triggeredFromAltTab, triggeredFromHomeKey);
            } catch (RemoteException e) {
                Log.e(TAG, "Failed to send overview hide event to launcher.", e);
            }
        }
    }

    @Override
    public void toggleRecentApps() {
        final Runnable toggleRecents = () -> {
            if (launchDumbOsRecents("com.dumbos.launcher.ACTION_TOGGLE_RECENTS")) {
                mOverviewProxyService.notifyToggleRecentApps();
                return;
            }
            IOverviewProxy overviewProxy = mOverviewProxyService.getProxy();
            if (overviewProxy != null) {
                try {
                    overviewProxy.onOverviewToggle();
                    mOverviewProxyService.notifyToggleRecentApps();
                } catch (RemoteException e) {
                    Log.e(TAG, "Cannot send toggle recents through proxy service.", e);
                }
            }
        };
        final Optional<CentralSurfaces> centralSurfacesOptional =
                mCentralSurfacesOptionalLazy.get();
        if (centralSurfacesOptional.map(CentralSurfaces::isKeyguardShowing).orElse(false)) {
            centralSurfacesOptional.get().executeRunnableDismissingKeyguard(
                    () -> mHandler.post(toggleRecents), null, true /* dismissShade */,
                    false /* afterKeyguardGone */,
                    true /* deferred */);
        } else {
            toggleRecents.run();
        }
    }

    private boolean launchDumbOsRecents(String action) {
        if (mContext == null) {
            return false;
        }
        try {
            try {
                ActivityManager.resumeAppSwitches();
            } catch (RemoteException ignored) {
            }
            Intent intent = new Intent(action);
            intent.setClassName("com.dumbos.launcher", "com.dumbos.launcher.RecentsActivity");
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            mContext.startActivityAsUser(intent, UserHandle.CURRENT);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "Failed to launch DumbOS RecentsActivity.", e);
            return false;
        }
    }
}
