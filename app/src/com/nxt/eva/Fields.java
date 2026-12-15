package com.nxt.eva;

import java.util.HashMap;

/** 小牛 BLE 字段表（由 niu-kqi 的 data/fields.json 自动生成，MIT 许可） */
public final class Fields {
    public static final class Spec {
        public final String code; public final String type; public final int len; public final String table;
        Spec(String code, String type, int len, String table) {
            this.code = code; this.type = type; this.len = len; this.table = table;
        }
        public String toString() { return code + ":" + type + "/" + len; }
    }

    private static final HashMap<String, Spec> BY_NAME = new HashMap<String, Spec>();
    private static final HashMap<String, Spec> BY_CODE = new HashMap<String, Spec>();

    private static void reg(String name, String code, String type, int len, String table) {
        Spec s = new Spec(code.toUpperCase(), type, len, table);
        BY_NAME.put(name, s);
        if (table.equals("kconfig")) BY_CODE.put(code.toUpperCase(), s);
        else if (!BY_CODE.containsKey(code.toUpperCase())) BY_CODE.put(code.toUpperCase(), s);
    }
    static {
        reg("alarm_cmd", "40001D", "U32", 4, "generic");
        reg("bd_module_ver", "10004E", "UTF-8", 8, "generic");
        reg("ble_mac", "4000A9", "HEX", 8, "generic");
        reg("bms_accumulated_c_energy", "330002", "U16", 2, "generic");
        reg("bms_accumulated_dc_energy", "330001", "U16", 2, "generic");
        reg("bms_bat_sta_rt", "31001D", "U16", 2, "generic");
        reg("bms_bat_to_cap", "310017", "U16", 2, "generic");
        reg("bms_c_cont", "310018", "U16", 2, "generic");
        reg("bms_c_cur_rt", "31001A", "U16", 2, "generic");
        reg("bms_dc_fl_t_rt", "31001E", "U8", 1, "generic");
        reg("bms_doop_dc_count", "330003", "U16", 2, "generic");
        reg("bms_extreme_c_timer", "330005", "U16", 2, "generic");
        reg("bms_extreme_dc_timer", "330004", "U16", 2, "generic");
        reg("bms_h_ver", "310003", "U8", 1, "generic");
        reg("bms_h_ver_n", "31003D", "UTF-8", 8, "generic");
        reg("bms_long_life_soc", "31005F", "U8", 1, "generic");
        reg("bms_p_pwrd", "310004", "UTF-8", 4, "generic");
        reg("bms_rated_vlt", "310016", "U8", 1, "generic");
        reg("bms_s_ver", "310002", "U8", 1, "generic");
        reg("bms_s_ver_n", "31003C", "UTF-8", 8, "generic");
        reg("bms_self_disc_rt", "330000", "U16", 2, "generic");
        reg("bms_sn_id", "310006", "UTF-8", 16, "generic");
        reg("bms_soc_rt", "31001C", "U8", 1, "generic");
        reg("bms_soh_rt", "31004C", "U8", 1, "generic");
        reg("car_sta", "40004E", "U32", 4, "generic");
        reg("db_aging_test_accon_time_sum_s", "100088", "U32", 4, "generic");
        reg("db_aging_test_time_sum_s", "100087", "U32", 4, "generic");
        reg("db_avg_energy_consumption_per_kilometer_trip", "100012", "U32", 4, "generic");
        reg("db_badge_id", "1000D8", "U16", 2, "generic");
        reg("db_bat2_soc", "10000B", "U8", 1, "generic");
        reg("db_bat_soc", "100006", "U8", 1, "generic");
        reg("db_brightness_precent", "10003B", "U8", 1, "generic");
        reg("db_cam_errcode", "100090", "U8", 1, "generic");
        reg("db_cam_remote_cmd", "1000E4", "U8", 1, "generic");
        reg("db_cfg_status", "100053", "U32", 4, "generic");
        reg("db_cfg_status2", "100081", "U32", 4, "generic");
        reg("db_consumption_this_day", "100093", "U8", 1, "generic");
        reg("db_crash_acc_x_threshold", "100070", "F32", 4, "generic");
        reg("db_crash_acc_y_threshold", "100071", "F32", 4, "generic");
        reg("db_crash_fall_time_threshold", "100072", "U16", 2, "generic");
        reg("db_dbcmd", "100052", "U16", 2, "generic");
        reg("db_dbcmd2", "100048", "U16", 2, "generic");
        reg("db_dc_cur", "100005", "U8", 1, "generic");
        reg("db_decorative_led_blue", "10003F", "U8", 1, "generic");
        reg("db_decorative_led_brightness2", "1000AA", "U8", 1, "generic");
        reg("db_decorative_led_green", "10003E", "U8", 1, "generic");
        reg("db_decorative_led_red", "10003D", "U8", 1, "generic");
        reg("db_ecu_cmd", "1000E2", "U8", 1, "generic");
        reg("db_energy_consumption_perc", "1000A5", "U8", 1, "generic");
        reg("db_energy_consumption_wh", "1000A6", "U32", 4, "generic");
        reg("db_enter_safe_mode", "100049", "U16", 2, "generic");
        reg("db_f_code", "10000A", "U8", 1, "generic");
        reg("db_face_name1", "1000EB", "UTF-8", 24, "generic");
        reg("db_face_name2", "1000EC", "UTF-8", 24, "generic");
        reg("db_face_name3", "1000ED", "UTF-8", 24, "generic");
        reg("db_face_name4", "1000EE", "UTF-8", 24, "generic");
        reg("db_face_name5", "1000EF", "UTF-8", 24, "generic");
        reg("db_file_cam_id", "1000E3", "U32", 4, "generic");
        reg("db_full_c_t", "100007", "U8", 1, "generic");
        reg("db_func_conf", "100050", "U32", 4, "generic");
        reg("db_func_conf2", "100080", "U32", 4, "generic");
        reg("db_gears", "100001", "U8", 1, "generic");
        reg("db_heading", "100036", "U8", 1, "generic");
        reg("db_hw_ver", "10004D", "UTF-8", 8, "generic");
        reg("db_island_notification", "1000EA", "HEX", 128, "generic");
        reg("db_lap_group_status", "100078", "U8", 1, "generic");
        reg("db_last_charge_time", "100094", "U32", 4, "generic");
        reg("db_lcd_cmd", "100077", "U8", 1, "generic");
        reg("db_left_menu_list", "1000E5", "U32", 4, "generic");
        reg("db_left_menu_set", "1000E6", "HEX", 12, "generic");
        reg("db_media_key_func_set", "1000CC", "U8", 1, "generic");
        reg("db_mileage", "100003", "U32", 4, "generic");
        reg("db_module_accon_time_s", "10008A", "U32", 4, "generic");
        reg("db_module_reboot_cnt", "100086", "U32", 4, "generic");
        reg("db_navigation_distance", "100029", "U16", 2, "generic");
        reg("db_navigation_rate", "100025", "S8", 1, "generic");
        reg("db_navigation_remain_mileage", "100027", "U16", 2, "generic");
        reg("db_navigation_remain_min", "100028", "U16", 2, "generic");
        reg("db_navigation_text_turn_information", "100026", "U16", 2, "generic");
        reg("db_overspeed_alarm_volume_level", "100058", "U8", 1, "generic");
        reg("db_password_display", "10003A", "U8", 1, "generic");
        reg("db_pet_backgrond_id", "1000BF", "U16", 2, "generic");
        reg("db_pet_backgrond_ota_rate", "1000C1", "U8", 1, "generic");
        reg("db_pet_finish_backgrond_id1", "1000D0", "U16", 2, "generic");
        reg("db_pet_finish_backgrond_id2", "1000D1", "U16", 2, "generic");
        reg("db_pet_finish_backgrond_id3", "1000D2", "U16", 2, "generic");
        reg("db_pet_finish_backgrond_id4", "1000D3", "U16", 2, "generic");
        reg("db_pet_finish_id1", "1000D4", "U16", 2, "generic");
        reg("db_pet_finish_id2", "1000D5", "U16", 2, "generic");
        reg("db_pet_finish_id3", "1000D6", "U16", 2, "generic");
        reg("db_pet_finish_id4", "1000D7", "U16", 2, "generic");
        reg("db_pet_id", "1000C0", "U16", 2, "generic");
        reg("db_pet_ota_rate", "1000C2", "U8", 1, "generic");
        reg("db_power_on_pwd", "100057", "U32", 4, "generic");
        reg("db_power_on_pwd2_expire_timestamp", "100074", "HEX", 4, "generic");
        reg("db_power_on_pwd3_expire_timestamp", "100075", "HEX", 4, "generic");
        reg("db_power_on_pwd_2", "100059", "U32", 4, "generic");
        reg("db_power_on_pwd_3", "10005A", "U32", 4, "generic");
        reg("db_power_on_pwd_4", "10005B", "U32", 4, "generic");
        reg("db_power_on_pwd_5", "10005C", "U32", 4, "generic");
        reg("db_power_on_pwd_expire_timestamp", "100073", "HEX", 4, "generic");
        reg("db_protcol_ver", "100051", "U32", 4, "generic");
        reg("db_rcu_bsd_degree", "1000B8", "U8", 1, "generic");
        reg("db_rcu_command", "1000B5", "U32", 4, "generic");
        reg("db_rcu_light_percent", "1000B9", "U8", 1, "generic");
        reg("db_rcu_rcw_length", "1000B7", "U16", 2, "generic");
        reg("db_rcu_state", "1000B6", "U8", 1, "generic");
        reg("db_reboot_cnt", "100085", "U32", 4, "generic");
        reg("db_regen", "100095", "U8", 1, "generic");
        reg("db_rot_disp_set", "1000AB", "U8", 1, "generic");
        reg("db_scooter_health_score", "1000A8", "U8", 1, "generic");
        reg("db_sentry_mode", "1000A9", "U8", 1, "generic");
        reg("db_sentry_mode_notice_text", "1000BB", "UTF-8", 48, "generic");
        reg("db_smt_result1", "10008B", "U32", 4, "generic");
        reg("db_smt_result2", "10008C", "U32", 4, "generic");
        reg("db_sn", "100046", "UTF-8", 16, "generic");
        reg("db_spe_vcb_state2", "1000DC", "U32", 4, "generic");
        reg("db_speed", "100002", "U8", 1, "generic");
        reg("db_status", "100000", "U16", 2, "generic");
        reg("db_status2", "10000C", "U16", 2, "generic");
        reg("db_status3", "100035", "U32", 4, "generic");
        reg("db_status4", "100076", "U32", 4, "generic");
        reg("db_status5", "10008F", "U32", 4, "generic");
        reg("db_status6", "1000D9", "U32", 4, "generic");
        reg("db_sw_ver", "10004C", "UTF-8", 8, "generic");
        reg("db_this_accon_time_s", "100089", "U32", 4, "generic");
        reg("db_this_trip_avg_speed", "100032", "U16", 2, "generic");
        reg("db_this_trip_mileage", "100018", "U32", 4, "generic");
        reg("db_this_trip_time", "100031", "U32", 4, "generic");
        reg("db_total_soc", "10000D", "U8", 1, "generic");
        reg("db_track_status", "10007C", "U8", 1, "generic");
        reg("db_traffic_light_distance", "1000CA", "U16", 2, "generic");
        reg("db_traffic_light_go_straight_array", "1000E9", "U32", 4, "generic");
        reg("db_traffic_light_left_array", "1000E7", "U32", 4, "generic");
        reg("db_traffic_light_right_array", "1000E8", "U32", 4, "generic");
        reg("db_ui_size", "10008E", "U8", 1, "generic");
        reg("db_usrdef_max_num", "10006C", "U8", 1, "generic");
        reg("db_usrdef_voice1", "10005D", "HEX", 4, "generic");
        reg("db_usrdef_voice10", "100066", "HEX", 4, "generic");
        reg("db_usrdef_voice11", "100067", "HEX", 4, "generic");
        reg("db_usrdef_voice12", "100068", "HEX", 4, "generic");
        reg("db_usrdef_voice13", "100069", "HEX", 4, "generic");
        reg("db_usrdef_voice14", "10006A", "HEX", 4, "generic");
        reg("db_usrdef_voice15", "10006B", "HEX", 4, "generic");
        reg("db_usrdef_voice2", "10005E", "HEX", 4, "generic");
        reg("db_usrdef_voice3", "10005F", "HEX", 4, "generic");
        reg("db_usrdef_voice4", "100060", "HEX", 4, "generic");
        reg("db_usrdef_voice5", "100061", "HEX", 4, "generic");
        reg("db_usrdef_voice6", "100062", "HEX", 4, "generic");
        reg("db_usrdef_voice7", "100063", "HEX", 4, "generic");
        reg("db_usrdef_voice8", "100064", "HEX", 4, "generic");
        reg("db_usrdef_voice9", "100065", "HEX", 4, "generic");
        reg("db_volume_level", "100055", "U8", 1, "generic");
        reg("db_volume_level_max", "100054", "U8", 1, "generic");
        reg("db_wifi_rssi", "100091", "S8", 1, "generic");
        reg("db_wink_disp_set", "1000AC", "U8", 1, "generic");
        reg("db_wink_key_func_set", "1000CB", "U8", 1, "generic");
        reg("ecu_app_random_num", "440017", "U32", 4, "generic");
        reg("ecu_battery", "400039", "U16", 2, "generic");
        reg("ecu_bt_blekey_signal_threshold", "440016", "S16", 2, "generic");
        reg("ecu_bt_blekey_signal_threshold2", "44001F", "S16", 2, "generic");
        reg("ecu_bt_car_state", "44002D", "U32", 4, "generic");
        reg("ecu_bt_cmd", "440004", "U32", 4, "generic");
        reg("ecu_bt_current_device_hash", "44002A", "U16", 2, "generic");
        reg("ecu_bt_delect_device_hash", "440029", "U16", 2, "generic");
        reg("ecu_bt_reboot_count", "440028", "U32", 4, "generic");
        reg("ecu_bt_signal", "440003", "S16", 2, "generic");
        reg("ecu_bt_signal_threshold_dm", "44002E", "U16", 2, "generic");
        reg("ecu_bt_slave_mac_1", "440006", "HEX", 8, "generic");
        reg("ecu_bt_slave_mac_2", "440007", "HEX", 8, "generic");
        reg("ecu_bt_status", "440005", "U32", 4, "generic");
        reg("ecu_bt_status2", "44002C", "U32", 4, "generic");
        reg("ecu_bt_t_mac", "440020", "HEX", 8, "generic");
        reg("ecu_bt_usrdef_voice_id1", "440021", "U16", 2, "generic");
        reg("ecu_bt_usrdef_voice_id2", "440022", "U16", 2, "generic");
        reg("ecu_bt_usrdef_voice_id3", "440023", "U16", 2, "generic");
        reg("ecu_bt_usrdef_voice_id4", "440024", "U16", 2, "generic");
        reg("ecu_bt_usrdef_voice_id5", "440025", "U16", 2, "generic");
        reg("ecu_bt_usrdef_voice_id6", "440026", "U16", 2, "generic");
        reg("ecu_bt_usrdef_voice_id7", "440027", "U16", 2, "generic");
        reg("ecu_bt_ver", "440000", "UTF-8", 8, "generic");
        reg("ecu_car_parameter", "400118", "U16", 2, "generic");
        reg("ecu_cfg2", "400109", "U32", 4, "generic");
        reg("ecu_cmd2", "400108", "U32", 4, "generic");
        reg("ecu_foc_ebs_level_set", "400123", "U8", 1, "generic");
        reg("ecu_foc_func_set", "400125", "U32", 4, "generic");
        reg("ecu_foc_high_speed_ratio", "40012D", "U8", 1, "generic");
        reg("ecu_foc_low_speed_ratio", "40012F", "U8", 1, "generic");
        reg("ecu_foc_mid_speed_ratio", "40012E", "U8", 1, "generic");
        reg("ecu_foc_sport_plus_response_time_set", "400124", "U8", 1, "generic");
        reg("ecu_gps_catche_flag", "400131", "U8", 1, "generic");
        reg("ecu_gps_catche_id", "400132", "U32", 4, "generic");
        reg("ecu_hard_ver", "400004", "UTF-8", 8, "generic");
        reg("ecu_nospeed_auto_close_time", "40010E", "U32", 4, "generic");
        reg("ecu_soft_ver", "400003", "UTF-8", 8, "generic");
        reg("ecu_state", "40004D", "U32", 4, "generic");
        reg("ecu_state2", "40009E", "U32", 4, "generic");
        reg("ecu_state3", "400133", "U32", 4, "generic");
        reg("ecu_total_power_consumption", "400130", "U32", 4, "generic");
        reg("emcu_back_wheel_pressure", "410013", "U16", 2, "generic");
        reg("emcu_back_wheel_pressure_h", "410019", "U16", 2, "generic");
        reg("emcu_back_wheel_pressure_l", "41001A", "U16", 2, "generic");
        reg("emcu_back_wheel_status", "410015", "U16", 2, "generic");
        reg("emcu_back_wheel_temperature", "410014", "S8", 1, "generic");
        reg("emcu_back_wheel_update_timstamp", "41001F", "U32", 4, "generic");
        reg("emcu_bms_charge_power_max", "41002E", "U16", 2, "generic");
        reg("emcu_bms_end_soc_set", "410026", "U8", 1, "generic");
        reg("emcu_car_state", "410024", "U32", 4, "generic");
        reg("emcu_cfg", "410027", "U32", 4, "generic");
        reg("emcu_cfg2", "410035", "U32", 4, "generic");
        reg("emcu_cfg2_cmd1", "410033", "U32", 4, "generic");
        reg("emcu_cmd", "410004", "U32", 4, "generic");
        reg("emcu_exdevice_state", "410008", "U32", 4, "generic");
        reg("emcu_foc_master_cfg", "41002B", "U8", 1, "generic");
        reg("emcu_foc_master_curve", "41002A", "HEX", 10, "generic");
        reg("emcu_foc_master_name", "41002C", "UTF-8", 20, "generic");
        reg("emcu_foc_usrmode_type", "410029", "U8", 1, "generic");
        reg("emcu_front_wheel_pressure", "41000F", "U16", 2, "generic");
        reg("emcu_front_wheel_pressure_h", "410017", "U16", 2, "generic");
        reg("emcu_front_wheel_pressure_l", "410018", "U16", 2, "generic");
        reg("emcu_front_wheel_status", "410011", "U16", 2, "generic");
        reg("emcu_front_wheel_temperature", "410010", "S8", 1, "generic");
        reg("emcu_front_wheel_update_timstamp", "41001E", "U32", 4, "generic");
        reg("emcu_func_list", "41001D", "U32", 4, "generic");
        reg("emcu_func_list2", "410038", "U32", 4, "generic");
        reg("emcu_guard_param", "410039", "U8", 1, "generic");
        reg("emcu_learn_to_ride_max_speed", "410031", "U8", 1, "generic");
        reg("emcu_learn_to_ride_mileage", "41002F", "U32", 4, "generic");
        reg("emcu_learn_to_ride_time", "410030", "U32", 4, "generic");
        reg("emcu_qc_charge_power_set", "410025", "U16", 2, "generic");
        reg("emcu_rcu_set", "41002D", "U8", 1, "generic");
        reg("emcu_vehicle_auto_off_time_s", "410037", "U16", 2, "generic");
        reg("emcu_vehicle_auto_off_type_set", "410036", "U8", 1, "generic");
        reg("foc_cmd2", "400112", "U8", 1, "generic");
        reg("foc_func_list", "200037", "U32", 4, "generic");
        reg("foc_id", "200001", "U8", 1, "generic");
        reg("foc_mode", "200002", "UTF-8", 16, "generic");
        reg("foc_sn", "200003", "UTF-8", 16, "generic");
        reg("lcu_cmd", "40001C", "U16", 2, "generic");
        reg("lcu_hard_ver", "700001", "UTF-8", 8, "generic");
        reg("lcu_soft_ver", "700000", "UTF-8", 8, "generic");
        reg("nfc_card_id_1", "47000A", "HEX", 4, "generic");
        reg("nfc_card_id_2", "47000B", "HEX", 4, "generic");
        reg("nfc_card_id_3", "47000C", "HEX", 4, "generic");
        reg("nfc_card_id_4", "47000D", "HEX", 4, "generic");
        reg("nfc_card_id_5", "47000E", "HEX", 4, "generic");
        reg("nfc_cfg", "470003", "U32", 4, "generic");
        reg("nfc_child_bond_state", "470007", "U32", 4, "generic");
        reg("nfc_cmd", "470004", "U16", 2, "generic");
        reg("nfc_state", "470005", "U32", 4, "generic");
        reg("qc_charge_outpower_max", "35001B", "U16", 2, "generic");
        reg("shaking_value", "400016", "U8", 1, "generic");
        reg("timestamp", "40004F", "U32", 4, "generic");
        reg("utc", "40000B", "S32", 4, "generic");
        reg("v35_alarm_state", "4000BB", "U32", 4, "generic");
        reg("db_k_cmd", "11000F", "U8", 1, "kconfig");
        reg("db_k_estimated_mileage", "11000D", "U16", 2, "kconfig");
        reg("db_k_f_code", "110006", "U8", 1, "kconfig");
        reg("db_k_function_cfg", "11000E", "U32", 4, "kconfig");
        reg("db_k_function_status", "110005", "U32", 4, "kconfig");
        reg("db_k_hw_ver", "110003", "UTF-8", 8, "kconfig");
        reg("db_k_navigation_distance", "11000B", "U16", 2, "kconfig");
        reg("db_k_navigation_name", "11000C", "UTF-8", 32, "kconfig");
        reg("db_k_navigation_rate", "110007", "U8", 1, "kconfig");
        reg("db_k_navigation_remain_mileage", "110009", "U16", 2, "kconfig");
        reg("db_k_navigation_remain_min", "11000A", "U16", 2, "kconfig");
        reg("db_k_navigation_text_turn_information", "110008", "U16", 2, "kconfig");
        reg("db_k_power_on_pwd_1", "110015", "U32", 4, "kconfig");
        reg("db_k_power_on_pwd_2", "110016", "U32", 4, "kconfig");
        reg("db_k_power_on_pwd_3", "110017", "U32", 4, "kconfig");
        reg("db_k_pwd1_expire_timestamp", "110018", "HEX", 4, "kconfig");
        reg("db_k_pwd2_expire_timestamp", "110019", "HEX", 4, "kconfig");
        reg("db_k_pwd3_expire_timestamp", "11001A", "HEX", 4, "kconfig");
        reg("db_k_realtime_status", "110004", "U32", 4, "kconfig");
        reg("db_k_security_log", "11001C", "HEX", 64, "kconfig");
        reg("db_k_sn", "110001", "UTF-8", 16, "kconfig");
        reg("db_k_sw_ver", "110002", "UTF-8", 8, "kconfig");
        reg("db_k_timestamp", "11001B", "U32", 4, "kconfig");
        reg("foc_k_accelerator_ad", "210006", "U16", 2, "kconfig");
        reg("foc_k_assist_def_max_speed", "21003E", "U16", 2, "kconfig");
        reg("foc_k_assist_max_speed", "21003D", "U16", 2, "kconfig");
        reg("foc_k_automatic_shutdown_en", "21002C", "U8", 1, "kconfig");
        reg("foc_k_brake1_ad", "210007", "U16", 2, "kconfig");
        reg("foc_k_brake2_ad", "210008", "U16", 2, "kconfig");
        reg("foc_k_cmd", "210016", "U16", 2, "kconfig");
        reg("foc_k_decorative_light_cmd", "210013", "HEX", 6, "kconfig");
        reg("foc_k_decorative_light_mode", "210012", "U8", 1, "kconfig");
        reg("foc_k_def_max_speed", "21003C", "U16", 2, "kconfig");
        reg("foc_k_function_status1", "21000F", "U32", 4, "kconfig");
        reg("foc_k_gears", "210009", "U8", 1, "kconfig");
        reg("foc_k_h_ver", "210003", "UTF-8", 8, "kconfig");
        reg("foc_k_lighting_control_status", "21000A", "U32", 4, "kconfig");
        reg("foc_k_max_speed", "21003B", "U16", 2, "kconfig");
        reg("foc_k_no_zero_start", "21002B", "U16", 2, "kconfig");
        reg("foc_k_realtime_status1", "210010", "U32", 4, "kconfig");
        reg("foc_k_rt_speed", "21000B", "U16", 2, "kconfig");
        reg("foc_k_s_ver", "210002", "UTF-8", 8, "kconfig");
        reg("foc_k_sn", "210004", "UTF-8", 16, "kconfig");
        reg("foc_k_throttle_mode_set", "210029", "U8", 1, "kconfig");
    }

    public static Spec get(String name) { return BY_NAME.get(name); }
    public static Spec byCode(String code) { return BY_CODE.get(code.toUpperCase()); }

    /** 按 code+value 解析推送帧；返回 {字段名或 code_XXX: 值} */
    public static java.util.LinkedHashMap<String, String> parseCoded(String hex) {
        java.util.LinkedHashMap<String, String> out = new java.util.LinkedHashMap<String, String>();
        int pos = 0;
        while (pos + 6 <= hex.length()) {
            String code = hex.substring(pos, pos + 6).toUpperCase();
            Spec s = byCode(code);
            if (s == null) { out.put("code_" + code, hex.substring(pos + 6)); break; }
            int end = pos + 6 + s.len * 2;
            if (end > hex.length()) break;
            out.put(nameOf(s), decode(s, hex.substring(pos + 6, end)));
            pos = end;
        }
        return out;
    }

    public static String nameOf(Spec s) {
        for (java.util.Map.Entry<String, Spec> e : BY_NAME.entrySet()) if (e.getValue() == s) return e.getKey();
        return s.code;
    }

    public static String decode(Spec s, String hexval) {
        if (s.type.equals("HEX")) return hexval;
        if (s.type.startsWith("U")) {
            try { return String.valueOf(Long.parseLong(hexval, 16)); } catch (Exception e) { return hexval; }
        }
        if (s.type.startsWith("S")) {
            try {
                long v = Long.parseLong(hexval, 16);
                int bits = hexval.length() * 4;
                if (bits < 64 && (v & (1L << (bits - 1))) != 0) v -= (1L << bits);
                return String.valueOf(v);
            } catch (Exception e) { return hexval; }
        }
        if (s.type.startsWith("F")) return "<float>" + hexval;
        try {
            byte[] b = Proto.unhex(hexval);
            int end = b.length;
            while (end > 0 && b[end - 1] == 0) end--;
            return new String(b, 0, end, "UTF-8");
        } catch (Exception e) { return hexval; }
    }
}
