package com.tripdesigner.price.infrastructure.persistence;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.time.LocalDate;

@Mapper
public interface TrainTicketInfoMapper extends BaseMapper<TrainTicketInfoPO> {

    @Select("SELECT * FROM train_ticket_info WHERE departure_station = #{departure} AND arrival_station = #{destination} ORDER BY departure_time")
    List<TrainTicketInfoPO> selectByRoute(@Param("departure") String departure, @Param("destination") String destination);

    @Select("SELECT * FROM train_ticket_info WHERE departure_station = #{departure} AND arrival_station = #{destination} AND ticket_class = #{ticketClass} ORDER BY departure_time")
    List<TrainTicketInfoPO> selectByRouteAndClass(@Param("departure") String departure, @Param("destination") String destination, @Param("ticketClass") String ticketClass);

    @Select("SELECT * FROM train_ticket_info WHERE train_number = #{trainNumber} ORDER BY ticket_class")
    List<TrainTicketInfoPO> selectByTrainNumber(@Param("trainNumber") String trainNumber);

    @Select("""
            <script>
            SELECT * FROM train_ticket_info
            WHERE departure_station = #{departure}
              AND arrival_station = #{destination}
              AND (service_date IS NULL OR service_date BETWEEN #{startDate} AND #{endDate})
              <if test='ticketClass != null'>AND ticket_class = #{ticketClass}</if>
            ORDER BY price, service_date NULLS LAST, departure_time
            </script>
            """)
    List<TrainTicketInfoPO> selectByRouteAndDateRange(
            @Param("departure") String departure,
            @Param("destination") String destination,
            @Param("ticketClass") String ticketClass,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate);
}
