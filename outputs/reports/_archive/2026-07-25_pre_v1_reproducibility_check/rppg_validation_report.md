# rPPG Validation Report (CHROM vs real BVP ground truth)

Overall: {'n_windows': 150, 'mae_bpm': 9.200679873021757, 'rmse_bpm': 14.958679808110338, 'pearson_r': 0.6350408844801041}

## Per subject
- s1: {'n_windows': 15, 'mae_bpm': 6.844335808529836, 'rmse_bpm': 10.210319302541594, 'pearson_r': -0.27814897308753916}
- s10: {'n_windows': 15, 'mae_bpm': 2.400943223736947, 'rmse_bpm': 3.1546513468263515, 'pearson_r': 0.7859360826578219}
- s2: {'n_windows': 15, 'mae_bpm': 4.105845916094022, 'rmse_bpm': 5.909282317057568, 'pearson_r': 0.7918400877338004}
- s3: {'n_windows': 15, 'mae_bpm': 1.4294463235249537, 'rmse_bpm': 1.8692824008816502, 'pearson_r': 0.9747148378075295}
- s4: {'n_windows': 15, 'mae_bpm': 4.498461926531691, 'rmse_bpm': 6.6714084834735505, 'pearson_r': -0.267877919914728}
- s5: {'n_windows': 15, 'mae_bpm': 6.795016633640713, 'rmse_bpm': 8.843278484558013, 'pearson_r': 0.8705070759830362}
- s6: {'n_windows': 15, 'mae_bpm': 8.802562247427822, 'rmse_bpm': 15.616839074720719, 'pearson_r': -0.22849413989379336}
- s7: {'n_windows': 15, 'mae_bpm': 3.721259922068264, 'rmse_bpm': 4.981713479706775, 'pearson_r': 0.255941807905809}
- s8: {'n_windows': 15, 'mae_bpm': 22.755947310507807, 'rmse_bpm': 24.143203879148736, 'pearson_r': 0.23354043568598906}
- s9: {'n_windows': 15, 'mae_bpm': 30.65297941815551, 'rmse_bpm': 33.32710676761919, 'pearson_r': -0.05617830359321092}

## Per task
- T1: {'n_windows': 50, 'mae_bpm': 6.296840637747948, 'rmse_bpm': 11.85147769068576, 'pearson_r': 0.7333781274529261}
- T2: {'n_windows': 50, 'mae_bpm': 11.612728894271472, 'rmse_bpm': 17.362639846996714, 'pearson_r': 0.5196472624370201}
- T3: {'n_windows': 50, 'mae_bpm': 9.69247008704585, 'rmse_bpm': 15.144884248331627, 'pearson_r': 0.6706837811025682}

## Subject trust flags (ground-truth-based)

```
subject_id  n_windows  bad_window_fraction  mean_abs_err_bpm  trusted
        s9         15             1.000000         30.652979    False
        s8         15             1.000000         22.755947    False
        s5         15             0.266667          6.795017     True
        s6         15             0.266667          8.802562     True
        s1         15             0.200000          6.844336     True
        s2         15             0.133333          4.105846     True
        s7         15             0.066667          3.721260     True
        s4         15             0.066667          4.498462     True
       s10         15             0.000000          2.400943     True
        s3         15             0.000000          1.429446     True
```

**Flagged, not trusted for Phase 2 rPPG/HRV features:** ['s9', 's8']
