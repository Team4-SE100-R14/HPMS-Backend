package com.hpms.service.paraclinical;

import com.hpms.dto.response.paraclinical.ParaclinicalOrderResponse;
import com.hpms.entity.paraclinical.MediaAttachment;
import com.hpms.entity.paraclinical.ParaclinicalOrder;
import com.hpms.entity.paraclinical.ParaclinicalOrderDetail;
import com.hpms.mapper.ParaclinicalMapper;
import com.hpms.repository.paraclinical.MediaAttachmentRepository;
import com.hpms.repository.paraclinical.ParaclinicalOrderDetailRepository;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Builds the full read model of an order (lines, results, files) with two queries however many lines it has.
 * Must run inside a transaction because the response is built from lazily loaded entities.
 */
@Component
public class ParaclinicalOrderAssembler {

    private final ParaclinicalOrderDetailRepository detailRepository;
    private final MediaAttachmentRepository attachmentRepository;

    public ParaclinicalOrderAssembler(ParaclinicalOrderDetailRepository detailRepository,
                                      MediaAttachmentRepository attachmentRepository) {
        this.detailRepository = detailRepository;
        this.attachmentRepository = attachmentRepository;
    }

    public ParaclinicalOrderResponse assemble(ParaclinicalOrder order) {
        List<ParaclinicalOrderDetail> details = detailRepository.findByOrderId(order.getOrderId());
        Map<String, List<MediaAttachment>> attachments = details.isEmpty()
                ? Map.of()
                : attachmentRepository.findByDetailIds(details.stream().map(ParaclinicalOrderDetail::getDetailId).toList())
                        .stream()
                        .collect(Collectors.groupingBy(a -> a.getOrderDetail().getDetailId()));
        return ParaclinicalMapper.toOrder(order, details, attachments);
    }
}
