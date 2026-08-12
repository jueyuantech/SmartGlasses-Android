package com.jueyuantech.glasses;

import static com.jueyuantech.glasses.common.Constants.DEVICE_MODEL_DEFAULT;
import static com.jueyuantech.glasses.common.Constants.DEVICE_MODEL_H3;
import static com.jueyuantech.glasses.common.Constants.DEVICE_MODEL_H6;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;

import androidx.fragment.app.Fragment;

import com.google.android.material.bottomsheet.BottomSheetDialogFragment;

import java.util.ArrayList;
import java.util.List;

/**
 * A simple {@link Fragment} subclass.
 * Use the {@link ModelSelectFragment#newInstance} factory method to
 * create an instance of this fragment.
 */
public class ModelSelectFragment extends BottomSheetDialogFragment implements View.OnClickListener {

    // TODO: Rename parameter arguments, choose names that match
    // the fragment initialization parameters, e.g. ARG_ITEM_NUMBER
    private static final String ARG_PARAM1 = "param1";
    private static final String ARG_PARAM2 = "param2";

    // TODO: Rename and change types of parameters
    private String mParam1;
    private String mParam2;

    private ImageView mCloseBtn;
    private ImageView mSureBtn;
    private ListView mConfigLv;
    private ModelConfigListAdapter configListAdapter;

    private int mCurrentSelectKey = DEVICE_MODEL_DEFAULT;

    public ModelSelectFragment() {
        // Required empty public constructor
    }

    /**
     * Use this factory method to create a new instance of
     * this fragment using the provided parameters.
     *
     * @param param1 Parameter 1.
     * @param param2 Parameter 2.
     * @return A new instance of fragment ModelSelectFragment.
     */
    // TODO: Rename and change types and number of parameters
    public static ModelSelectFragment newInstance(String param1, String param2) {
        ModelSelectFragment fragment = new ModelSelectFragment();
        Bundle args = new Bundle();
        args.putString(ARG_PARAM1, param1);
        args.putString(ARG_PARAM2, param2);
        fragment.setArguments(args);
        return fragment;
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getArguments() != null) {
            mParam1 = getArguments().getString(ARG_PARAM1);
            mParam2 = getArguments().getString(ARG_PARAM2);
        }
        setStyle(STYLE_NORMAL, R.style.FuncConfigDialog);
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container,
                             Bundle savedInstanceState) {
        // Inflate the layout for this fragment
        View rootView = inflater.inflate(R.layout.fragment_model_select, container, false);
        mCloseBtn = rootView.findViewById(R.id.iv_close);
        mCloseBtn.setOnClickListener(this);

        mSureBtn = rootView.findViewById(R.id.iv_sure);
        mSureBtn.setOnClickListener(this);

        mConfigLv = rootView.findViewById(R.id.lv_config);
        return rootView;
    }

    @Override
    public void onResume() {
        super.onResume();

        updateView();
        updateConfigList();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
    }

    @Override
    public void onClick(View v) {
        switch (v.getId()) {
            case R.id.iv_close:
                dismiss();
                break;
            case R.id.iv_sure:
                // MmkvUtil.encode(MMKV_DEVICE_MODEL_KEY, mCurrentSelectKey);
                if (mListener != null) {
                    mListener.onConfirm(mCurrentSelectKey);
                }
                dismiss();
                break;
            default:
        }
    }

    private void updateView() {

    }

    private void updateConfigList() {
        List<ModelSelectItem> itemList = new ArrayList<>();

        itemList.add(new ModelSelectItem("H6", DEVICE_MODEL_H6, R.mipmap.ic_device_model_h6));
        itemList.add(new ModelSelectItem("H3", DEVICE_MODEL_H3, R.mipmap.ic_device_model_h3));

        configListAdapter = new ModelConfigListAdapter(getContext(), itemList);
        configListAdapter.setSelectedKey(mCurrentSelectKey);
        mConfigLv.setAdapter(configListAdapter);

        mConfigLv.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                ModelSelectItem selectedItem = itemList.get(position);
                int selectedValue = selectedItem.getValue();

                configListAdapter.setSelectedKey(selectedValue);
                mCurrentSelectKey = selectedValue;
            }
        });
    }

    public interface Listener {
        void onConfirm(int model);
    }

    private Listener mListener;

    public void setListener(Listener listener) {
        mListener = listener;
    }

    class ModelConfigListAdapter extends BaseAdapter {

        private Context context;
        private List<ModelSelectItem> items;
        private int selectedPosition = -1;
        private int selectedKey = 0;
        private int pHorizontal;
        private int pVertical;

        public ModelConfigListAdapter(Context context, List<ModelSelectItem> items) {
            this.context = context;
            this.items = items;
            float density = context.getResources().getDisplayMetrics().density;
            pHorizontal = (int) (20 * density);
            pVertical = (int) (10 * density);
        }

        @Override
        public int getCount() {
            return items.size();
        }

        @Override
        public Object getItem(int position) {
            return items.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            ViewHolder holder;
            if (convertView == null) {
                convertView = LayoutInflater.from(context).inflate(R.layout.item_model_select, parent, false);
                holder = new ViewHolder();
                holder.titleTv = convertView.findViewById(R.id.tv_title);
                holder.imgIv = convertView.findViewById(R.id.iv_img);
                convertView.setTag(holder);
            } else {
                holder = (ViewHolder) convertView.getTag();
            }
            ModelSelectItem item = items.get(position);
            holder.titleTv.setText(item.getText());
            holder.imgIv.setImageResource(item.getImageResId());

            if (selectedKey == item.getValue()) {
                convertView.setBackgroundResource(R.drawable.bg_model_selected);
                holder.titleTv.setTextColor(context.getResources().getColor(R.color.blue_button_bg));
            } else {
                convertView.setBackgroundResource(R.drawable.bg_model_unselected);
                holder.titleTv.setTextColor(context.getResources().getColor(R.color.black));
            }
            convertView.setPadding(pHorizontal, pVertical, pHorizontal, pVertical);

            return convertView;
        }

        public void setSelectedPosition(int position) {
            selectedPosition = position;
            notifyDataSetChanged();
        }

        public void setSelectedKey(int key) {
            selectedKey = key;
            notifyDataSetChanged();
        }
    }

    class ViewHolder {
        TextView titleTv;
        ImageView imgIv;
    }
}
