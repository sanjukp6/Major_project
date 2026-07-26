# rPPG Validation Report (CHROM vs real BVP ground truth)

Overall: {'n_windows': 285, 'mae_bpm': 8.01448559569496, 'rmse_bpm': 13.419619095017302, 'pearson_r': 0.5242107419215792}

## Per subject
- s1: {'n_windows': 15, 'mae_bpm': 6.844335808529837, 'rmse_bpm': 10.210319302541595, 'pearson_r': -0.27814897308753905}
- s10: {'n_windows': 15, 'mae_bpm': 2.400943223736948, 'rmse_bpm': 3.1546513468263537, 'pearson_r': 0.785936082657822}
- s11: {'n_windows': 15, 'mae_bpm': 12.687618184229681, 'rmse_bpm': 15.89308741991334, 'pearson_r': -0.3386448557841212}
- s12: {'n_windows': 15, 'mae_bpm': 4.58460384295394, 'rmse_bpm': 6.086276350575624, 'pearson_r': 0.8427933269489206}
- s13: {'n_windows': 15, 'mae_bpm': 8.42149947838718, 'rmse_bpm': 11.417436457573118, 'pearson_r': 0.12326079788009581}
- s14: {'n_windows': 15, 'mae_bpm': 17.695607415676132, 'rmse_bpm': 21.67073159879782, 'pearson_r': -0.6068467861646002}
- s15: {'n_windows': 15, 'mae_bpm': 3.1913605377616223, 'rmse_bpm': 5.396872073946691, 'pearson_r': 0.25663711003423156}
- s16: {'n_windows': 15, 'mae_bpm': 1.934097038931921, 'rmse_bpm': 2.9169122878958875, 'pearson_r': 0.48018366832481646}
- s17: {'n_windows': 15, 'mae_bpm': 2.9244828490688053, 'rmse_bpm': 4.9747563785019, 'pearson_r': 0.8003461214161254}
- s18: {'n_windows': 15, 'mae_bpm': 1.033570479447142, 'rmse_bpm': 1.6626040526992183, 'pearson_r': 0.6283083545369695}
- s19: {'n_windows': 15, 'mae_bpm': 8.08813677201012, 'rmse_bpm': 15.206947086979664, 'pearson_r': -0.14356399487475105}
- s2: {'n_windows': 15, 'mae_bpm': 4.105845916094022, 'rmse_bpm': 5.909282317057568, 'pearson_r': 0.7918400877338004}
- s3: {'n_windows': 15, 'mae_bpm': 1.4294463235249537, 'rmse_bpm': 1.8692824008816515, 'pearson_r': 0.97471483780753}
- s4: {'n_windows': 15, 'mae_bpm': 4.205912916051833, 'rmse_bpm': 6.520297715705342, 'pearson_r': -0.35605312981532333}
- s5: {'n_windows': 15, 'mae_bpm': 6.795016633640713, 'rmse_bpm': 8.843278484558013, 'pearson_r': 0.8705070759830362}
- s6: {'n_windows': 15, 'mae_bpm': 8.802562247427824, 'rmse_bpm': 15.61683907472072, 'pearson_r': -0.22849413989379322}
- s7: {'n_windows': 15, 'mae_bpm': 3.721259922068264, 'rmse_bpm': 4.981713479706775, 'pearson_r': 0.255941807905809}
- s8: {'n_windows': 15, 'mae_bpm': 22.755947310507807, 'rmse_bpm': 24.143203879148736, 'pearson_r': 0.23354043568598906}
- s9: {'n_windows': 15, 'mae_bpm': 30.65297941815551, 'rmse_bpm': 33.32710676761919, 'pearson_r': -0.05617830359321092}

## Per task
- T1: {'n_windows': 95, 'mae_bpm': 4.092646642594889, 'rmse_bpm': 8.760726114728087, 'pearson_r': 0.7294035960813576}
- T2: {'n_windows': 95, 'mae_bpm': 11.249459256542838, 'rmse_bpm': 16.054797192886117, 'pearson_r': 0.42053503272779275}
- T3: {'n_windows': 95, 'mae_bpm': 8.701350887947155, 'rmse_bpm': 14.344047371787234, 'pearson_r': 0.5137758775650231}

## Subject trust flags (ground-truth-based)

```
subject_id  n_windows  bad_window_fraction  mean_abs_err_bpm  trusted
        s9         15             1.000000         30.652979    False
        s8         15             1.000000         22.755947    False
       s14         15             0.666667         17.695607    False
       s11         15             0.466667         12.687618     True
       s13         15             0.333333          8.421499     True
        s6         15             0.266667          8.802562     True
        s5         15             0.266667          6.795017     True
       s19         15             0.266667          8.088137     True
        s1         15             0.200000          6.844336     True
       s12         15             0.200000          4.584604     True
        s2         15             0.133333          4.105846     True
        s7         15             0.066667          3.721260     True
        s4         15             0.066667          4.205913     True
       s17         15             0.066667          2.924483     True
       s15         15             0.066667          3.191361     True
       s10         15             0.000000          2.400943     True
       s16         15             0.000000          1.934097     True
       s18         15             0.000000          1.033570     True
        s3         15             0.000000          1.429446     True
```

**Flagged, not trusted for Phase 2 rPPG/HRV features:** ['s9', 's8', 's14']
