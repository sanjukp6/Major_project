# rPPG Validation Report (CHROM vs real BVP ground truth)

Overall: {'n_windows': 165, 'mae_bpm': 9.491078900360671, 'rmse_bpm': 15.040000709927318, 'pearson_r': 0.6049685665268981}

## Per subject
- s1: {'n_windows': 15, 'mae_bpm': 6.844335808529836, 'rmse_bpm': 10.210319302541594, 'pearson_r': -0.27814897308753916}
- s10: {'n_windows': 15, 'mae_bpm': 2.400943223736947, 'rmse_bpm': 3.1546513468263515, 'pearson_r': 0.7859360826578219}
- s11: {'n_windows': 15, 'mae_bpm': 12.687618184229681, 'rmse_bpm': 15.89308741991334, 'pearson_r': -0.3386448557841212}
- s2: {'n_windows': 15, 'mae_bpm': 4.105845916094022, 'rmse_bpm': 5.909282317057568, 'pearson_r': 0.7918400877338004}
- s3: {'n_windows': 15, 'mae_bpm': 1.4294463235249537, 'rmse_bpm': 1.8692824008816502, 'pearson_r': 0.9747148378075295}
- s4: {'n_windows': 15, 'mae_bpm': 4.205912916051833, 'rmse_bpm': 6.520297715705342, 'pearson_r': -0.35605312981532333}
- s5: {'n_windows': 15, 'mae_bpm': 6.795016633640713, 'rmse_bpm': 8.843278484558013, 'pearson_r': 0.8705070759830362}
- s6: {'n_windows': 15, 'mae_bpm': 8.802562247427822, 'rmse_bpm': 15.616839074720719, 'pearson_r': -0.22849413989379336}
- s7: {'n_windows': 15, 'mae_bpm': 3.721259922068264, 'rmse_bpm': 4.981713479706775, 'pearson_r': 0.255941807905809}
- s8: {'n_windows': 15, 'mae_bpm': 22.755947310507807, 'rmse_bpm': 24.143203879148736, 'pearson_r': 0.23354043568598906}
- s9: {'n_windows': 15, 'mae_bpm': 30.65297941815551, 'rmse_bpm': 33.32710676761919, 'pearson_r': -0.05617830359321092}

## Per task
- T1: {'n_windows': 55, 'mae_bpm': 6.163703156619135, 'rmse_bpm': 11.41917236592049, 'pearson_r': 0.7247276830204564}
- T2: {'n_windows': 55, 'mae_bpm': 12.322055077050551, 'rmse_bpm': 17.749473292377676, 'pearson_r': 0.48634752280732163}
- T3: {'n_windows': 55, 'mae_bpm': 9.987478467412325, 'rmse_bpm': 15.269694312081436, 'pearson_r': 0.6383722803992941}

## Subject trust flags (ground-truth-based)

```
subject_id  n_windows  bad_window_fraction  mean_abs_err_bpm  trusted
        s8         15             1.000000         22.755947    False
        s9         15             1.000000         30.652979    False
       s11         15             0.466667         12.687618     True
        s5         15             0.266667          6.795017     True
        s6         15             0.266667          8.802562     True
        s1         15             0.200000          6.844336     True
        s2         15             0.133333          4.105846     True
        s7         15             0.066667          3.721260     True
        s4         15             0.066667          4.205913     True
       s10         15             0.000000          2.400943     True
        s3         15             0.000000          1.429446     True
```

**Flagged, not trusted for Phase 2 rPPG/HRV features:** ['s8', 's9']
