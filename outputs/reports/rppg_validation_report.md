# rPPG Validation Report (CHROM vs real BVP ground truth)

Overall: {'n_windows': 180, 'mae_bpm': 9.08220597891011, 'rmse_bpm': 14.506494507393151, 'pearson_r': 0.6100399686081962}

## Per subject
- s1: {'n_windows': 15, 'mae_bpm': 6.844335808529837, 'rmse_bpm': 10.210319302541595, 'pearson_r': -0.27814897308753905}
- s10: {'n_windows': 15, 'mae_bpm': 2.400943223736948, 'rmse_bpm': 3.1546513468263537, 'pearson_r': 0.785936082657822}
- s11: {'n_windows': 15, 'mae_bpm': 12.687618184229681, 'rmse_bpm': 15.89308741991334, 'pearson_r': -0.3386448557841212}
- s12: {'n_windows': 15, 'mae_bpm': 4.584603842953937, 'rmse_bpm': 6.086276350575624, 'pearson_r': 0.8427933269489207}
- s2: {'n_windows': 15, 'mae_bpm': 4.105845916094022, 'rmse_bpm': 5.909282317057568, 'pearson_r': 0.7918400877338004}
- s3: {'n_windows': 15, 'mae_bpm': 1.4294463235249537, 'rmse_bpm': 1.8692824008816515, 'pearson_r': 0.97471483780753}
- s4: {'n_windows': 15, 'mae_bpm': 4.205912916051833, 'rmse_bpm': 6.520297715705342, 'pearson_r': -0.35605312981532333}
- s5: {'n_windows': 15, 'mae_bpm': 6.795016633640713, 'rmse_bpm': 8.843278484558013, 'pearson_r': 0.8705070759830362}
- s6: {'n_windows': 15, 'mae_bpm': 8.802562247427824, 'rmse_bpm': 15.61683907472072, 'pearson_r': -0.22849413989379322}
- s7: {'n_windows': 15, 'mae_bpm': 3.721259922068264, 'rmse_bpm': 4.981713479706775, 'pearson_r': 0.255941807905809}
- s8: {'n_windows': 15, 'mae_bpm': 22.755947310507807, 'rmse_bpm': 24.143203879148736, 'pearson_r': 0.23354043568598906}
- s9: {'n_windows': 15, 'mae_bpm': 30.65297941815551, 'rmse_bpm': 33.32710676761919, 'pearson_r': -0.05617830359321092}

## Per task
- T1: {'n_windows': 60, 'mae_bpm': 5.852523349325348, 'rmse_bpm': 10.960021213385586, 'pearson_r': 0.7258921426104673}
- T2: {'n_windows': 60, 'mae_bpm': 12.105611586268655, 'rmse_bpm': 17.22975468953498, 'pearson_r': 0.4924448163795963}
- T3: {'n_windows': 60, 'mae_bpm': 9.288483001136333, 'rmse_bpm': 14.639967111290538, 'pearson_r': 0.6443383727511732}

## Subject trust flags (ground-truth-based)

```
subject_id  n_windows  bad_window_fraction  mean_abs_err_bpm  trusted
        s9         15             1.000000         30.652979    False
        s8         15             1.000000         22.755947    False
       s11         15             0.466667         12.687618     True
        s5         15             0.266667          6.795017     True
        s6         15             0.266667          8.802562     True
        s1         15             0.200000          6.844336     True
       s12         15             0.200000          4.584604     True
        s2         15             0.133333          4.105846     True
        s7         15             0.066667          3.721260     True
        s4         15             0.066667          4.205913     True
       s10         15             0.000000          2.400943     True
        s3         15             0.000000          1.429446     True
```

**Flagged, not trusted for Phase 2 rPPG/HRV features:** ['s9', 's8']
