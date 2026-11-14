package net.yupol.transmissionremote.app.torrentlist;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Rect;
import android.os.Bundle;
import android.preference.PreferenceManager;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.util.Log;
import android.view.ActionMode;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.octo.android.robospice.persistence.exception.SpiceException;
import com.octo.android.robospice.request.listener.RequestListener;

import net.yupol.transmissionremote.app.R;
import net.yupol.transmissionremote.app.TransmissionRemote;
import net.yupol.transmissionremote.app.TransmissionRemote.OnFilterSelectedListener;
import net.yupol.transmissionremote.app.TransmissionRemote.OnSortingChangedListener;
import net.yupol.transmissionremote.app.TransmissionRemote.OnTorrentsUpdatedListener;
import net.yupol.transmissionremote.app.filtering.Filter;
import net.yupol.transmissionremote.app.filtering.NameFilter;
import net.yupol.transmissionremote.app.model.json.Torrent;
import net.yupol.transmissionremote.app.model.json.Torrents;
import net.yupol.transmissionremote.app.transport.BaseSpiceActivity;
import net.yupol.transmissionremote.app.transport.TransportManager;
import net.yupol.transmissionremote.app.transport.request.ReannounceTorrentRequest;
import net.yupol.transmissionremote.app.transport.request.RenameRequest;
import net.yupol.transmissionremote.app.transport.request.Request;
import net.yupol.transmissionremote.app.transport.request.SetLocationRequest;
import net.yupol.transmissionremote.app.transport.request.StartTorrentRequest;
import net.yupol.transmissionremote.app.transport.request.StopTorrentRequest;
import net.yupol.transmissionremote.app.transport.request.TorrentGetRequest;
import net.yupol.transmissionremote.app.transport.request.VerifyTorrentRequest;
import net.yupol.transmissionremote.app.utils.ColorUtils;
import net.yupol.transmissionremote.app.utils.DividerItemDecoration;
import net.yupol.transmissionremote.app.utils.TextUtils;
import net.yupol.transmissionremote.app.utils.diff.Equals;
import net.yupol.transmissionremote.app.utils.diff.ListDiff;
import net.yupol.transmissionremote.app.utils.diff.Range;

import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

public class TorrentListFragment extends Fragment implements ChooseLocationDialogFragment.OnLocationSelectedListener, RenameDialogFragment.OnNameSelectedListener {

    private static final String TAG = TorrentListFragment.class.getSimpleName();
    private static final String CHOOSE_LOCATION_FRAGMENT_TAG = "choose_location_fragment_tag";
    private static final String RENAME_TORRENT_FRAGMENT_TAG = "rename_torrent_fragment_tag";
    private static final String KEY_ACTION_MODE = "key_action_mode";
    private static final String KEY_SELECTION = "key_selection";

    private static final String MAX_STRING = "999.9 MB/s";
    private static final Equals<Torrent> DISPLAYED_FIELDS_EQUALS_IMPL = new DisplayedFieldsEquals();
    private static final long UPDATE_REQUEST_DELAY = 500;

    private static final NameFilter NAME_FILTER = new NameFilter();

    private static final long ETA_INFINITE_THRESHOLD = TimeUnit.DAYS.toSeconds(7);

    private TransmissionRemote app;
    private TransportManager getTransportManager() {
        return ((BaseSpiceActivity) requireActivity()).getTransportManager();
    }

    private Collection<Torrent> allTorrents = Collections.emptyList();
    private final Set<String> updateRequests = new HashSet<>();
    private TransportManager updateRequestsManager;

    private final OnTorrentsUpdatedListener torrentsListener = torrents -> {
        allTorrents = torrents;
        TorrentListFragment.this.updateTorrentList();
    };

    private final OnFilterSelectedListener filterListener = filter -> updateTorrentList();

    private final OnSortingChangedListener sortingListener = comparator -> updateTorrentList();

    private OnTorrentSelectedListener torrentSelectedListener;
    private TorrentsAdapter adapter;
    private TextView emptyText;

    private ContextualActionBarListener cabListener;

    private boolean inSearchMode = false;
    private String searchQuery;

    private MenuItem removeMenuItem;
    private MenuItem pauseMenuItem;
    private MenuItem startMenuItem;
    private MenuItem startNowMenuItem;
    private MenuItem renameMenuItem;
    private MenuItem setLocationMenuItem;
    private MenuItem verifyMenuItem;
    private MenuItem reannonceMenuItem;

    private final ActionMode.Callback actionModeCallback = new ActionMode.Callback() {
        @Override
        public boolean onCreateActionMode(ActionMode mode, Menu menu) {
            MenuInflater inflater = mode.getMenuInflater();
            inflater.inflate(R.menu.context_torrent_list_menu, menu);
            inflater.inflate(R.menu.torrent_actions_menu, menu);

            if (cabListener != null) cabListener.onCABOpen();

            return true;
        }

        @Override
        public boolean onPrepareActionMode(ActionMode mode, Menu menu) {
            removeMenuItem = menu.findItem(R.id.action_remove_torrents);
            pauseMenuItem = menu.findItem(R.id.action_pause);
            startMenuItem = menu.findItem(R.id.action_start);
            startNowMenuItem = menu.findItem(R.id.action_start_now);
            if (app.getActiveServer() != null && app.getActiveServer().getBackend() == net.yupol.transmissionremote.app.server.Server.Backend.DELUGE) {
                startNowMenuItem.setVisible(false);
            }
            renameMenuItem = menu.findItem(R.id.action_rename);
            setLocationMenuItem = menu.findItem(R.id.action_set_location);
            verifyMenuItem = menu.findItem(R.id.action_verify);
            reannonceMenuItem = menu.findItem(R.id.action_reannounce);
            return false;
        }

        @Override
        public boolean onActionItemClicked(ActionMode mode, MenuItem item) {
            switch (item.getItemId()) {
                case R.id.action_remove_torrents:
                    String[] torrentsToRemove = adapter.getSelectedItemsIds();
                    RemoveTorrentsDialogFragment.newInstance(torrentsToRemove)
                            .show(getChildFragmentManager(), RemoveTorrentsDialogFragment.TAG_REMOVE_TORRENTS_DIALOG);
                    mode.finish();
                    return true;
                case R.id.action_select_all:
                    if (adapter.getSelectedItemsCount() < adapter.getItemCount()) {
                        adapter.selectAll();
                    } else {
                        adapter.clearSelection();
                    }
                    return true;
                case R.id.action_pause:
                    sendStopTorrentsRequest(adapter.getSelectedItemsIds());
                    mode.finish();
                    return true;
                case R.id.action_start:
                    sendStartTorrentsRequest(adapter.getSelectedItemsIds(), false);
                    mode.finish();
                    return true;
                case R.id.action_start_now:
                    sendStartTorrentsRequest(adapter.getSelectedItemsIds(), true);
                    mode.finish();
                    return true;
                case R.id.action_rename:
                    int[] selectedPositions = adapter.getSelectedItemsPositions();
                    if (selectedPositions.length == 1) {
                        Torrent torrent = adapter.getItemAtPosition(selectedPositions[0]);
                        renameTorrent(torrent);
                    }
                    mode.finish();
                    return true;
                case R.id.action_set_location:
                    showChooseLocationDialog();
                    return true;
                case R.id.action_verify:
                    getTransportManager().doRequest(new VerifyTorrentRequest(adapter.getSelectedItemsIds()), null);
                    mode.finish();
                    return true;
                case R.id.action_reannounce:
                    getTransportManager().doRequest(new ReannounceTorrentRequest(adapter.getSelectedItemsIds()), null);
                    mode.finish();
                    return true;
            }
            return false;
        }

        @Override
        public void onDestroyActionMode(ActionMode mode) {
            adapter.clearSelection();
            actionMode = null;
            requireActivity().getWindow().setStatusBarColor(Color.TRANSPARENT);

            if (cabListener != null) cabListener.onCABClose();
        }
    };
    private ActionMode actionMode;
    private int[] restoredSelection;
    private RecyclerView recyclerView;

    @Override
    public void onAttach(@NonNull Context context) {
        super.onAttach(context);

        Activity activity = getActivity();

        app = (TransmissionRemote) requireActivity().getApplication();
        app.addOnFilterSetListener(filterListener);
        app.addOnSortingChangedListeners(sortingListener);

        if (!(activity instanceof BaseSpiceActivity))
            throw new IllegalStateException("Fragment must be used with BaseSpiceActivity");

        if (activity instanceof OnTorrentSelectedListener) {
            torrentSelectedListener = (OnTorrentSelectedListener) activity;
        }

        if (activity instanceof ContextualActionBarListener) {
            cabListener = (ContextualActionBarListener) activity;
        }
    }

    @Nullable
    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.torrent_list_layout, container, false);

        recyclerView = view.findViewById(R.id.torrent_list_recycler_view);
        recyclerView.setLayoutManager(new LinearLayoutManager(getActivity()));
        recyclerView.addItemDecoration(new DividerItemDecoration(container.getContext()));
        recyclerView.setItemAnimator(null);
        adapter = new TorrentsAdapter(container.getContext());
        adapter.registerAdapterDataObserver(new RecyclerView.AdapterDataObserver() {
            @Override
            public void onChanged() {
                super.onChanged();
            }
        });
        recyclerView.setAdapter(adapter);

        emptyText = view.findViewById(R.id.torrent_list_empty_text);

        if (savedInstanceState != null) {
            if (savedInstanceState.getBoolean(KEY_ACTION_MODE, false)) {
                actionMode = requireActivity().startActionMode(actionModeCallback);
            }
            restoredSelection = savedInstanceState.getIntArray(KEY_SELECTION);
        }

        return view;
    }

    @Override
    public void onStart() {
        super.onStart();
        app.addTorrentsUpdatedListener(torrentsListener);
        allTorrents = app.getTorrents();

        updateTorrentList();
        if (restoredSelection != null && !allTorrents.isEmpty()) {
            adapter.setSelectedItemsPositions(restoredSelection);
        }
        restoredSelection = null;
    }

    @Override
    public void onStop() {
        app.removeTorrentsUpdatedListener(torrentsListener);
        if (actionMode != null) {
            actionMode.finish();
        }
        super.onStop();
    }

    @Override
    public void onResume() {
        super.onResume();

        boolean showFab = PreferenceManager.getDefaultSharedPreferences(getContext())
                .getBoolean(getString(R.string.show_add_torrent_fab_key), true);
        recyclerView.setPadding(0, 0, 0, showFab ? getResources().getDimensionPixelOffset(R.dimen.fab_size_normal) : 0);
    }

    @Override
    public void onDetach() {
        app.removeOnFilterSelectedListener(filterListener);
        app.removeOnSortingChangedListener(sortingListener);
        super.onDetach();
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(KEY_ACTION_MODE, actionMode != null);
        outState.putIntArray(KEY_SELECTION, adapter.getSelectedItemsPositions());
    }

    @Override
    public void onLocationSelected(String path, boolean moveData) {
        String[] torrentIds = adapter.getSelectedItemsIds();
        if (actionMode != null) {
            actionMode.finish();
        }
        getTransportManager().doRequest(new SetLocationRequest(path, moveData, torrentIds), new RequestListener<Void>() {
            @Override
            public void onRequestSuccess(Void aVoid) {
                if (isAdded() && app.getActiveServer().getBackend() == net.yupol.transmissionremote.app.server.Server.Backend.DELUGE) {
                    android.widget.Toast.makeText(requireContext(), R.string.deluge_move_requested, android.widget.Toast.LENGTH_LONG).show();
                }
            }

            @Override
            public void onRequestFailure(SpiceException spiceException) {
                Log.e(TAG, "Failed to set location", spiceException);
                if (isAdded()) android.widget.Toast.makeText(requireContext(), R.string.torrent_request_failed, android.widget.Toast.LENGTH_LONG).show();
            }
        });
    }

    @Override
    public void onNameSelected(String torrentId, String path, String name) {
        getTransportManager().doRequest(new RenameRequest(torrentId, path, name), new RequestListener<Void>() {
            @Override
            public void onRequestSuccess(Void aVoid) {}

            @Override
            public void onRequestFailure(SpiceException spiceException) {
                Log.e(TAG, "Failed to rename torrent", spiceException);
                if (isAdded()) android.widget.Toast.makeText(requireContext(), R.string.torrent_request_failed, android.widget.Toast.LENGTH_LONG).show();
            }
        });
    }

    public void search(String query) {
        searchQuery = query;
        inSearchMode = !query.isEmpty();
        updateTorrentList();
    }

    public void closeSearch() {
        inSearchMode = false;
        updateTorrentList();
    }

    private void updateTorrentList() {
        resetUpdateRequestsIfServerChanged();
        Filter filter = inSearchMode ? NAME_FILTER.withQuery(searchQuery) : app.getActiveFilter();
        Comparator<Torrent> comparator = app.getSortComparator();
        List<Torrent> torrentsToShow = allTorrents.stream()
                .filter(filter)
                .sorted(comparator)
                .collect(Collectors.toList());

        ListDiff<Torrent> diff = new ListDiff<>(adapter.getTorrents(), torrentsToShow, DISPLAYED_FIELDS_EQUALS_IMPL);
        adapter.setTorrents(torrentsToShow);

        if (diff.containStructuralChanges()) {
            adapter.notifyDataSetChanged();
        } else if (inSearchMode) {
            for (int i=0; i<adapter.getItemCount(); i++) {
                adapter.notifyItemChanged(i);
            }
        } else {
            List<Range> changes = diff.getChangedItems();
            for (Range change : changes) {
                for (int position = change.start; position < change.start + change.count; position++) {
                    Torrent torrent = torrentsToShow.get(position);
                    if (!updateRequests.contains(torrent.getStableId())) {
                        adapter.notifyItemChanged(position);
                    }
                }
            }
        }

        if (actionMode != null) {
            adapter.updateSelection();
        }

        setEmptyText(getResources().getString(filter.getEmptyMessageResId()));
        updateEmptyTextVisibility();
    }

    private void setEmptyText(String text) {
        emptyText.setText(text);
    }

    private void updateEmptyTextVisibility() {
        emptyText.setVisibility(adapter.getItemCount() > 0 ? View.GONE : View.VISIBLE);
    }

    private void showChooseLocationDialog() {
        ChooseLocationDialogFragment dialog = new ChooseLocationDialogFragment();
        dialog.setTargetFragment(this, 0);
        dialog.show(requireActivity().getSupportFragmentManager(), CHOOSE_LOCATION_FRAGMENT_TAG);
    }

    private class TorrentsAdapter extends RecyclerView.Adapter<ViewHolder> {

        private final Context context;
        private List<Torrent> torrents = Collections.emptyList();
        private final Set<String> selectedItemsIds = new LinkedHashSet<>();
        private final int accentColor;

        public TorrentsAdapter(Context context) {
            this.context = context;
            accentColor = ColorUtils.resolveColor(context, R.attr.colorAccent, R.color.accent);
        }

        public void setTorrents(List<Torrent> torrents) {
            this.torrents = torrents;
        }

        public List<Torrent> getTorrents() {
            return torrents;
        }

        @Override
        public int getItemCount() {
            return torrents.size();
        }

        public Torrent getItemAtPosition(int position) {
            return torrents.get(position);
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            View itemView = LayoutInflater.from(parent.getContext()).inflate(R.layout.torrent_list_item, parent, false);
            final ViewHolder viewHolder = new ViewHolder(itemView);

            itemView.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (actionMode == null) {
                        if (torrentSelectedListener != null) {
                            torrentSelectedListener.onTorrentSelected(viewHolder.torrent);
                        }
                    } else {
                        v.setSelected(true);
                        toggleSelection(viewHolder.getAdapterPosition());
                    }
                }
            });

            itemView.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    if (actionMode != null) {
                        return false;
                    }

                    actionMode = requireActivity().startActionMode(actionModeCallback);
                    toggleSelection(viewHolder.getAdapterPosition());
                    return true;
                }
            });

            return viewHolder;
        }

        @Override
        public void onBindViewHolder(ViewHolder holder, int position) {
            final Torrent torrent = getItemAtPosition(position);
            holder.setTorrent(torrent);
            holder.pauseResumeBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    PlayPauseButton btn = (PlayPauseButton) v;
                    boolean wasPaused = btn.isPaused();
                    btn.toggle();

                    Request<Void> request = wasPaused
                            ? new StartTorrentRequest(Collections.singletonList(torrent))
                            : new StopTorrentRequest(Collections.singletonList(torrent));
                    sendRequestAndUpdateTorrents(request, torrent.getStableId());
                }
            });

            if (inSearchMode) {
                Spannable text = new SpannableString(torrent.getName());
                String torrentNameLowerCase = torrent.getName().toLowerCase();
                String searchQueryLowerCase = searchQuery.toLowerCase();
                int start = torrentNameLowerCase.indexOf(searchQueryLowerCase);
                while (start >= 0) {
                    int end = start + searchQuery.length();
                    text.setSpan(new ForegroundColorSpan(accentColor), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    start = torrentNameLowerCase.indexOf(searchQueryLowerCase, end);
                }
                holder.nameText.setText(text);
            } else {
                holder.nameText.setText(torrent.getName());
            }

            String downloadedText;
            boolean isCompleted = torrent.isCompleted();
            if (isCompleted) {
                if (torrent.getTotalSize() == torrent.getSizeWhenDone()) {
                    downloadedText = TextUtils.displayableSize(torrent.getTotalSize());
                } else {
                    downloadedText = context.getString(R.string.downloaded_text,
                            TextUtils.displayableSize(torrent.getSizeWhenDone()),
                            TextUtils.displayableSize(torrent.getTotalSize()));
                }
            } else {
                long downloaded = torrent.getSizeWhenDone() - torrent.getLeftUntilDone();
                downloadedText = context.getString(R.string.downloaded_text,
                        TextUtils.displayableSize(downloaded),
                        TextUtils.displayableSize(torrent.getSizeWhenDone()));
            }
            holder.downloadedTextView.setText(downloadedText);

            double uploadRatio = Math.max(torrent.getUploadRatio(), 0.0);
            String uploadedText = context.getString(R.string.uploaded_text,
                    TextUtils.displayableSize(torrent.getUploadedSize()), uploadRatio);
            holder.uploadedTextView.setText(uploadedText);

            boolean isRechecking = torrent.getRecheckProgress() > 0.0;
            double progress = isRechecking ? torrent.getRecheckProgress() : torrent.getPercentDone();

            holder.progressBar.setProgress((int) (progress * holder.progressBar.getMax()));

            boolean isPaused = torrent.isPaused();
            int progressbarDrawable = R.drawable.torrent_progressbar;
            if (isPaused) {
                progressbarDrawable = R.drawable.torrent_progressbar_disabled;
            } else if (isRechecking) {
                progressbarDrawable = R.drawable.torrent_progressbar_rechecking;
            } else if (isCompleted) {
                progressbarDrawable = R.drawable.torrent_progressbar_finished;
            }
            holder.progressBar.setProgressDrawable(ContextCompat.getDrawable(context, progressbarDrawable));

            holder.downloadRateText.setText(TextUtils.speedText(torrent.getDownloadRate()));
            holder.uploadRateText.setText(TextUtils.speedText(torrent.getUploadRate()));

            holder.percentDoneText.setVisibility(!isCompleted || isRechecking ? View.VISIBLE : View.GONE);
            holder.remainingTimeText.setVisibility(isCompleted || isRechecking ? View.GONE : View.VISIBLE);
            if (isRechecking) {
                String progressText = getString(R.string.checking_progress_text, 100 * progress);
                holder.percentDoneText.setText(progressText);
            } else if (!isCompleted) {
                String progressText = String.format(Locale.getDefault(), "%.2f%%", 100 * progress);
                holder.percentDoneText.setText(progressText);

                long eta = torrent.getEta();
                String etaText;
                if (eta < 0) etaText = getString(R.string.eta_unknown);
                else if (eta > ETA_INFINITE_THRESHOLD) etaText = getString(R.string.eta_infinite);
                else etaText = getString(R.string.eta, TextUtils.displayableTime(torrent.getEta()));
                holder.remainingTimeText.setText(etaText);
            }

            holder.pauseResumeBtn.setPaused(isPaused);

            Torrent.Error error = torrent.getError();
            if (error == Torrent.Error.NONE) {
                holder.errorMsgView.setVisibility(View.GONE);
            } else {
                String errorMsg = torrent.getErrorMessage();
                if (errorMsg != null && !errorMsg.trim().isEmpty()) {
                    holder.errorMsgView.setVisibility(View.VISIBLE);
                    holder.errorMsgView.setText(errorMsg);
                    @DrawableRes final int errorIconRes = error.isWarning() ? R.drawable.ic_warning : R.drawable.ic_error;
                    holder.errorMsgView.setCompoundDrawablesWithIntrinsicBounds(errorIconRes, 0, 0, 0);
                } else {
                    holder.errorMsgView.setVisibility(View.GONE);
                }
            }

            holder.selectedOverlay.setVisibility(isSelected(position) ? View.VISIBLE : View.INVISIBLE);
        }

        public int getSelectedItemsCount() {
            return selectedItemsIds.size();
        }

        public int[] getSelectedItemsPositions() {
            int[] positions = new int[selectedItemsIds.size()];
            int i = 0;
            for (String id : selectedItemsIds) positions[i++] = getPositionByTorrentId(id);
            return positions;
        }

        public void setSelectedItemsPositions(int[] positions) {
            for (int position : positions) {
                if (position >= 0 && position < getItemCount())
                    selectedItemsIds.add(getItemAtPosition(position).getStableId());
            }
            notifyDataSetChanged();
        }

        public String[] getSelectedItemsIds() {
            return selectedItemsIds.toArray(new String[0]);
        }

        public boolean isSelected(int position) {
            return selectedItemsIds.contains(getItemAtPosition(position).getStableId());
        }

        public void toggleSelection(int position) {
            String id = getItemAtPosition(position).getStableId();
            if (selectedItemsIds.contains(id)) {
                selectedItemsIds.remove(id);
            } else {
                selectedItemsIds.add(id);
            }
            notifyItemChanged(position);
            updateCABTitle();
            updateOptionsMenu();
        }

        public void selectAll() {
            for (int i=0; i<getItemCount(); i++) {
                selectedItemsIds.add(getItemAtPosition(i).getStableId());
                notifyItemChanged(i);
            }
            updateCABTitle();
            updateOptionsMenu();
        }

        public void clearSelection() {
            int[] positions = getSelectedItemsPositions();
            selectedItemsIds.clear();
            for (int position : positions) {
                notifyItemChanged(position);
            }
            updateCABTitle();
            updateOptionsMenu();
        }

        public void updateSelection() {
            selectedItemsIds.removeIf(id -> getPositionByTorrentId(id) < 0);

            updateCABTitle();
            updateOptionsMenu();
        }

        private void updateCABTitle() {
            int count = adapter.getSelectedItemsCount();
            String text = getResources().getQuantityString(R.plurals.torrents, count, count);
            actionMode.setTitle(text);
        }

        private void updateOptionsMenu() {
            if (actionMode != null) {
                int count = adapter.getSelectedItemsCount();

                removeMenuItem.setEnabled(count > 0);
                pauseMenuItem.setEnabled(count > 0);
                startMenuItem.setEnabled(count > 0);
                startNowMenuItem.setEnabled(count > 0);
                renameMenuItem.setEnabled(count == 1);
                setLocationMenuItem.setEnabled(count > 0);
                verifyMenuItem.setEnabled(count > 0);
                reannonceMenuItem.setEnabled(count > 0);
            }
        }

        private void updateTorrent(Torrent torrent) {
            int position = getPositionByTorrentId(torrent.getStableId());
            if (position >= 0) {
                torrents.set(position, torrent);
                notifyItemChanged(position);
            }
        }

        private int getPositionByTorrentId(String torrentId) {
            for (int i=0; i<torrents.size(); i++) {
                if (torrents.get(i).getStableId().equals(torrentId))
                    return i;
            }
            return -1;
        }
    }

    private void sendTorrentGetRequest(final String... torrentIds) {
        resetUpdateRequestsIfServerChanged();
        for (String id : torrentIds) {
            updateRequests.add(id);
        }

        final TransportManager requestManager = getTransportManager();
        requestManager.doRequest(new TorrentGetRequest(torrentIds), new RequestListener<Torrents>() {
            @Override
            public void onRequestFailure(SpiceException spiceException) {
                removeIds();
                Log.e(TAG, "Failed to update torrent", spiceException);
            }

            @Override
            public void onRequestSuccess(Torrents torrents) {
                removeIds();
                if (!isAdded() || requestManager != getTransportManager()) return;
                for (Torrent torrent : torrents) {
                    adapter.updateTorrent(torrent);
                }
            }

            private void removeIds() {
                if (requestManager != updateRequestsManager) return;
                for (String id : torrentIds) {
                    updateRequests.remove(id);
                }
            }
        }, UPDATE_REQUEST_DELAY);
    }

    private void resetUpdateRequestsIfServerChanged() {
        TransportManager current = getTransportManager();
        if (current != updateRequestsManager) {
            updateRequests.clear();
            updateRequestsManager = current;
        }
    }

    private void sendStopTorrentsRequest(final String... ids) {
        sendRequestAndUpdateTorrents(new StopTorrentRequest(ids), ids);
    }

    private void sendStartTorrentsRequest(final String[] ids, boolean noQueue) {
        sendRequestAndUpdateTorrents(new StartTorrentRequest(ids, noQueue), ids);
    }

    private <T> void sendRequestAndUpdateTorrents(Request<T> request, final String... torrentIds) {
        final TransportManager requestManager = getTransportManager();
        requestManager.doRequest(request, new RequestListener<T>() {
            @Override
            public void onRequestFailure(SpiceException spiceException) {
                if (isAdded()) android.widget.Toast.makeText(requireContext(), R.string.torrent_request_failed, android.widget.Toast.LENGTH_LONG).show();
                if (isAdded() && requestManager == getTransportManager()) sendTorrentGetRequest(torrentIds);
            }

            @Override
            public void onRequestSuccess(Object result) {
                if (isAdded() && requestManager == getTransportManager()) sendTorrentGetRequest(torrentIds);
            }
        });
    }

    private void renameTorrent(Torrent torrent) {
        RenameDialogFragment dialogFragment = RenameDialogFragment.newInstance(torrent.getStableId(), torrent.getName(), torrent.getName());
        dialogFragment.show(getChildFragmentManager(), RENAME_TORRENT_FRAGMENT_TAG);
    }

    private static class ViewHolder extends RecyclerView.ViewHolder {

        public Torrent torrent;

        public final TextView nameText;
        public final TextView downloadedTextView;
        public final TextView uploadedTextView;
        public final ProgressBar progressBar;
        public final TextView downloadRateText;
        public final TextView uploadRateText;
        public final TextView percentDoneText;
        public final TextView remainingTimeText;
        public final PlayPauseButton pauseResumeBtn;
        public final TextView errorMsgView;
        public final View selectedOverlay;

        public ViewHolder(View itemView) {
            super(itemView);
            nameText = itemView.findViewById(R.id.name);
            downloadedTextView = itemView.findViewById(R.id.downloaded_text);
            uploadedTextView = itemView.findViewById(R.id.uploaded_text);
            progressBar = itemView.findViewById(R.id.progress_bar);

            downloadRateText = itemView.findViewById(R.id.download_rate);
            uploadRateText = itemView.findViewById(R.id.upload_rate);
            Rect bounds = new Rect();
            downloadRateText.getPaint().getTextBounds(MAX_STRING, 0, MAX_STRING.length(), bounds);
            int maxWidth = bounds.width();
            downloadRateText.setWidth(maxWidth);
            uploadRateText.setWidth(maxWidth);

            percentDoneText = itemView.findViewById(R.id.percent_done_text);
            remainingTimeText = itemView.findViewById(R.id.remaining_time_text);

            pauseResumeBtn = itemView.findViewById(R.id.pause_resume_button);

            errorMsgView = itemView.findViewById(R.id.error_message);

            selectedOverlay = itemView.findViewById(R.id.selected_overlay);
        }

        public void setTorrent(Torrent torrent) {
            this.torrent = torrent;
        }
    }

    private static class DisplayedFieldsEquals implements Equals<Torrent> {
        @Override
        public boolean equals(Torrent t1, Torrent t2) {
            if (t1 == null) return t2 == null;

            if (!t1.getStableId().equals(t2.getStableId())) return false;
            if (t1.getTotalSize() != t2.getTotalSize()) return false;
            if (Double.compare(t1.getPercentDone(), t2.getPercentDone()) != 0) return false;
            if (Double.compare(t1.getRecheckProgress(), t2.getRecheckProgress()) != 0) return false;
            if (t1.getStatus() != t2.getStatus()) return false;
            if (t1.getDownloadRate() != t2.getDownloadRate()) return false;
            if (t1.getUploadRate() != t2.getUploadRate()) return false;
            if (t1.getUploadedSize() != t2.getUploadedSize()) return false;
            if (Double.compare(t1.getUploadRatio(), t2.getUploadRatio()) != 0) return false;
            if (t1.getErrorId() != t2.getErrorId()) return false;
            String t1Name = t1.getName();
            String t2Name = t2.getName();
            return t1Name != null ? t1Name.equals(t2Name) : t2Name != null;
        }
    }

    public interface OnTorrentSelectedListener {
        void onTorrentSelected(Torrent torrent);
    }

    public interface ContextualActionBarListener {
        void onCABOpen();
        void onCABClose();
    }
}
